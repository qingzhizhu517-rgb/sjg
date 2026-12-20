package com.sjg.service;

import com.sjg.exception.ContentNotFoundException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sjg.dto.PageResult;
import com.sjg.entity.Event;
import com.sjg.entity.PoemEvent;
import com.sjg.mapper.EventMapper;
import com.sjg.mapper.PoemEventMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import org.springframework.beans.factory.annotation.Autowired;

@Service
public class EventService {

    private final EventMapper eventMapper;
    private final PoemEventMapper poemEventMapper;
    private final ContentGovernanceCleanupService governanceCleanup;

    public EventService(EventMapper eventMapper, PoemEventMapper poemEventMapper) {
        this(eventMapper, poemEventMapper, null);
    }

    @Autowired
    public EventService(EventMapper eventMapper, PoemEventMapper poemEventMapper,
                        ContentGovernanceCleanupService governanceCleanup) {
        this.eventMapper = eventMapper;
        this.poemEventMapper = poemEventMapper;
        this.governanceCleanup = governanceCleanup;
    }

    public PageResult<Event> list(int page, int size, String keyword) {
        LambdaQueryWrapper<Event> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(Event::getTitle, keyword)
                   .or().like(Event::getDescription, keyword));
        }
        wrapper.orderByDesc(Event::getId);
        Page<Event> result = eventMapper.selectPage(new Page<>(page, size), wrapper);
        return new PageResult<>(result.getRecords(), result.getTotal(), page, size);
    }

    public Event getById(Long id) { return eventMapper.selectById(id); }
    @Transactional
    public void create(Event event) {
        ContentWrite.validateId(null, event.getId());
        ContentWrite.validateTitle(null, event.getTitle());
        event.setCreatedAt(null);
        event.setUpdatedAt(null);
        ContentWrite.requireOne(eventMapper.insert(event));
        if (governanceCleanup != null) governanceCleanup.ensureNeedsReview("event", event.getId());
    }

    @Transactional
    public void update(Long id, Event event) {
        if (id == null || id <= 0 || eventMapper.selectById(id) == null) {
            throw new ContentNotFoundException("事件不存在");
        }
        if (event == null) throw new IllegalArgumentException("事件不能为空");
        ContentWrite.validateId(id, event.getId());
        ContentWrite.validateTitle(id, event.getTitle());
        event.setId(id);
        event.setCreatedAt(null);
        event.setUpdatedAt(null);
        ContentWrite.requireOne(eventMapper.updateById(event));
        if (governanceCleanup != null) governanceCleanup.resetReviewForEdit("event", id);
    }
    @Transactional
    public void delete(Long id) {
        if (ContentWrite.lockById(eventMapper, id) == null) throw new ContentNotFoundException("事件不存在");
        // 1. 先删除诗词-事件关联表中的记录，以避免外键约束错误
        poemEventMapper.delete(new LambdaQueryWrapper<PoemEvent>().eq(PoemEvent::getEventId, id));
        if (governanceCleanup != null) governanceCleanup.deleteEntityReferences("event", id);
        // 3. 再删除事件本身
        ContentWrite.requireOne(eventMapper.deleteById(id));
    }

    @Transactional
    public int importFromExcel(MultipartFile file) {
        var records = SpreadsheetRow.read(file, row -> {
            Event entry = new Event();
            entry.setTitle(row.text(0));
            entry.setDynastyId(row.id(1));
            entry.setYear(row.year(2));
            entry.setDescription(row.text(3));
            entry.setSignificance(row.text(4));
            return entry;
        });
        records.forEach(this::create);
        return records.size();
    }
}
