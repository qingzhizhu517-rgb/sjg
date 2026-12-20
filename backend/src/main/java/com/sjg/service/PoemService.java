package com.sjg.service;

import com.sjg.exception.ContentNotFoundException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sjg.dto.PageResult;
import com.sjg.entity.Poem;
import com.sjg.entity.PoemEvent;
import com.sjg.mapper.PoemMapper;
import com.sjg.mapper.PoemEventMapper;
import com.sjg.mapper.PoetMapper;
import com.sjg.mapper.ScenicSpotMapper;
import com.sjg.entity.Poet;
import com.sjg.entity.ScenicSpot;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class PoemService {

    private final PoemMapper poemMapper;
    private final PoemEventMapper poemEventMapper;
    private final PoetMapper poetMapper;
    private final ScenicSpotMapper spotMapper;
    private final ContentGovernanceCleanupService governanceCleanup;

    public PoemService(PoemMapper poemMapper, PoemEventMapper poemEventMapper,
                       PoetMapper poetMapper, ScenicSpotMapper spotMapper) {
        this(poemMapper, poemEventMapper, poetMapper, spotMapper, null);
    }

    @Autowired
    public PoemService(PoemMapper poemMapper, PoemEventMapper poemEventMapper,
                       PoetMapper poetMapper, ScenicSpotMapper spotMapper,
                       ContentGovernanceCleanupService governanceCleanup) {
        this.poemMapper = poemMapper;
        this.poemEventMapper = poemEventMapper;
        this.poetMapper = poetMapper;
        this.spotMapper = spotMapper;
        this.governanceCleanup = governanceCleanup;
    }

    public PageResult<Poem> list(int page, int size, String keyword) {
        return list(page, size, keyword, null);
    }

    public PageResult<Poem> listPublished(int page, int size, String keyword, String region) {
        return listInternal(page, size, keyword, region, true);
    }

    /**
     * 分页查询（可选按区域）。
     * 归属规则: spot_id 指向该城景点; 无 spot 的诗按作者籍贯匹配该城(兜底);
     * 两条链路都无匹配时返回空(该城暂无诗词归属)。
     * 用于「每城文化页」的本城诗词聚合。
     */
    public PageResult<Poem> list(int page, int size, String keyword, String region) {
        return listInternal(page, size, keyword, region, false);
    }

    private PageResult<Poem> listInternal(int page, int size, String keyword, String region, boolean publishedOnly) {
        LambdaQueryWrapper<Poem> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(Poem::getTitle, keyword)
                   .or().like(Poem::getContent, keyword));
        }
        if (StringUtils.hasText(region)) {
            List<Long> spotIds = spotMapper.selectList(
                    new LambdaQueryWrapper<ScenicSpot>()
                            .eq(ScenicSpot::getRegion, region))
                    .stream().map(ScenicSpot::getId).toList();
            List<Long> poetIds = poetMapper.selectList(
                    new LambdaQueryWrapper<Poet>()
                            .like(Poet::getBirthplace, region))
                    .stream().map(Poet::getId).toList();
            wrapper.and(w -> {
                if (!spotIds.isEmpty()) {
                    w.in(Poem::getSpotId, spotIds);
                }
                if (!poetIds.isEmpty()) {
                    if (!spotIds.isEmpty()) w.or();
                    w.nested(n -> n.isNull(Poem::getSpotId).in(Poem::getPoetId, poetIds));
                }
                if (spotIds.isEmpty() && poetIds.isEmpty()) {
                    w.eq(Poem::getId, -1L); // 无任何归属 → 空结果
                }
            });
        }
        if (publishedOnly) {
            wrapper.inSql(Poem::getId,
                    "SELECT entity_id FROM content_review WHERE entity_type = 'poem' AND status = 'published'");
        }
        wrapper.orderByDesc(Poem::getId);
        Page<Poem> result = poemMapper.selectPage(new Page<>(page, size), wrapper);
        return new PageResult<>(result.getRecords(), result.getTotal(), page, size);
    }

    public Poem getById(Long id) { return poemMapper.selectById(id); }
    @Transactional
    public void create(Poem poem) {
        ContentWrite.validateId(null, poem.getId());
        ContentWrite.validateTitle(null, poem.getTitle());
        poem.setCreatedAt(null);
        poem.setUpdatedAt(null);
        ContentWrite.requireOne(poemMapper.insert(poem));
        if (governanceCleanup != null) governanceCleanup.ensureNeedsReview("poem", poem.getId());
    }

    @Transactional
    public void update(Long id, Poem poem) {
        if (id == null || id <= 0 || poemMapper.selectById(id) == null) {
            throw new ContentNotFoundException("诗词不存在");
        }
        if (poem == null) throw new IllegalArgumentException("诗词不能为空");
        ContentWrite.validateId(id, poem.getId());
        ContentWrite.validateTitle(id, poem.getTitle());
        poem.setId(id);
        poem.setCreatedAt(null);
        poem.setUpdatedAt(null);
        ContentWrite.requireOne(poemMapper.updateById(poem));
        if (governanceCleanup != null) governanceCleanup.resetReviewForEdit("poem", id);
    }
    @Transactional
    public void delete(Long id) {
        if (ContentWrite.lockById(poemMapper, id) == null) throw new ContentNotFoundException("诗词不存在");
        // 1. 先删除诗词-事件关联表中的记录，以避免外键约束错误
        poemEventMapper.delete(new LambdaQueryWrapper<PoemEvent>().eq(PoemEvent::getPoemId, id));
        if (governanceCleanup != null) governanceCleanup.deletePoems(java.util.List.of(id));
        // 3. 再删除诗词本身
        ContentWrite.requireOne(poemMapper.deleteById(id));
    }

    @Transactional
    public int importFromExcel(MultipartFile file) {
        var records = SpreadsheetRow.read(file, row -> {
            Poem entry = new Poem();
            entry.setTitle(row.text(0));
            entry.setContent(row.text(1));
            entry.setPoetId(row.id(2));
            entry.setDynastyId(row.id(3));
            entry.setSpotId(row.id(4));
            entry.setAnnotation(row.text(5));
            entry.setBackground(row.text(6));
            entry.setAudioUrl(row.text(7));
            entry.setVideoUrl(row.text(8));
            entry.setSentimentTags(parseSentimentTags(row.text(9)));
            return entry;
        });
        records.forEach(this::create);
        return records.size();
    }

    private String parseSentimentTags(String val) {
        if (!StringUtils.hasText(val)) return null;
        val = val.trim();
        if (val.startsWith("[")) return val;
        StringBuilder sb = new StringBuilder("[");
        String[] tags = val.split("[,，、]");
        for (int i = 0; i < tags.length; i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(tags[i].trim()).append("\"");
        }
        sb.append("]");
        return sb.toString();
    }
}
