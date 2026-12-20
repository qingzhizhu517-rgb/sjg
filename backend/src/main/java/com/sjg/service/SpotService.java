package com.sjg.service;

import com.sjg.exception.ContentNotFoundException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sjg.dto.PageResult;
import com.sjg.entity.Poem;
import com.sjg.entity.ScenicSpot;
import com.sjg.mapper.ScenicSpotMapper;
import com.sjg.mapper.PoemMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class SpotService {

    private final ScenicSpotMapper spotMapper;
    private final PoemMapper poemMapper;
    private final ContentGovernanceCleanupService governanceCleanup;

    public SpotService(ScenicSpotMapper spotMapper, PoemMapper poemMapper) {
        this(spotMapper, poemMapper, null);
    }

    @Autowired
    public SpotService(ScenicSpotMapper spotMapper, PoemMapper poemMapper,
                       ContentGovernanceCleanupService governanceCleanup) {
        this.spotMapper = spotMapper;
        this.poemMapper = poemMapper;
        this.governanceCleanup = governanceCleanup;
    }

    public PageResult<ScenicSpot> list(int page, int size, String keyword, String region) {
        return listInternal(page, size, keyword, region, false);
    }

    public PageResult<ScenicSpot> listPublished(int page, int size, String keyword, String region) {
        return listInternal(page, size, keyword, region, true);
    }

    private PageResult<ScenicSpot> listInternal(int page, int size, String keyword, String region,
                                                boolean publishedOnly) {
        LambdaQueryWrapper<ScenicSpot> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(ScenicSpot::getName, keyword)
                   .or().like(ScenicSpot::getAddress, keyword));
        }
        if (StringUtils.hasText(region)) {
            wrapper.eq(ScenicSpot::getRegion, region);
        }
        if (publishedOnly) {
            wrapper.inSql(ScenicSpot::getId,
                    "SELECT entity_id FROM content_review WHERE entity_type = 'scenic_spot' AND status = 'published'");
        }
        wrapper.orderByDesc(ScenicSpot::getId);
        Page<ScenicSpot> result = spotMapper.selectPage(new Page<>(page, size), wrapper);
        return new PageResult<>(result.getRecords(), result.getTotal(), page, size);
    }

    public ScenicSpot getById(Long id) { return spotMapper.selectById(id); }
    @Transactional
    public void create(ScenicSpot spot) {
        ContentWrite.validateId(null, spot.getId());
        ContentWrite.validateTitle(null, spot.getName());
        spot.setCreatedAt(null);
        spot.setUpdatedAt(null);
        ContentWrite.requireOne(spotMapper.insert(spot));
        if (governanceCleanup != null) governanceCleanup.ensureNeedsReview("scenic_spot", spot.getId());
    }

    @Transactional
    public void update(Long id, ScenicSpot spot) {
        if (id == null || id <= 0 || spotMapper.selectById(id) == null) {
            throw new ContentNotFoundException("景点不存在");
        }
        if (spot == null) throw new IllegalArgumentException("景点不能为空");
        ContentWrite.validateId(id, spot.getId());
        ContentWrite.validateTitle(id, spot.getName());
        spot.setId(id);
        spot.setCreatedAt(null);
        spot.setUpdatedAt(null);
        ContentWrite.requireOne(spotMapper.updateById(spot));
        if (governanceCleanup != null) governanceCleanup.resetReviewForEdit("scenic_spot", id);
    }

    /**
     * 各区域景点数。
     * 一次性只取 region 列再在内存分组，替代原先「逐个区域一次 COUNT」的 9 次查询。
     */
    public Map<String, Long> countByRegion() {
        List<ScenicSpot> spots = spotMapper.selectList(
            new LambdaQueryWrapper<ScenicSpot>().select(ScenicSpot::getRegion)
                    // 治理门禁：只计已发布景点，与 listPublished 口径一致
                    .inSql(ScenicSpot::getId,
                            "SELECT entity_id FROM content_review WHERE entity_type = 'scenic_spot' AND status = 'published'"));
        Map<String, Long> counts = new HashMap<>();
        for (ScenicSpot spot : spots) {
            String region = spot.getRegion();
            if (!StringUtils.hasText(region)) continue;
            counts.merge(region, 1L, Long::sum);
        }
        return counts;
    }

    /**
     * 删除景点：级联清理关联数据
     * 1. 将引用该景点的诗词的 spot_id 置为 null（保留诗词不删除）
     * 2. 删除景点本身
     */
    @Transactional
    public void delete(Long id) {
        if (ContentWrite.lockById(spotMapper, id) == null) throw new ContentNotFoundException("景点不存在");
        // 1. 将引用该景点的诗词的 spot_id 置空
        UpdateWrapper<Poem> clearSpot = new UpdateWrapper<Poem>()
            .eq("spot_id", id)
            .set("spot_id", null);
        poemMapper.update(null, clearSpot);
        if (governanceCleanup != null) governanceCleanup.deleteEntityReferences("scenic_spot", id);
        // 3. 删除景点本身
        ContentWrite.requireOne(spotMapper.deleteById(id));
    }

    @Transactional
    public int importFromExcel(MultipartFile file) {
        var records = SpreadsheetRow.read(file, row -> {
            ScenicSpot entry = new ScenicSpot();
            entry.setName(row.text(0));
            entry.setRegion(row.text(1));
            entry.setAddress(row.text(2));
            entry.setLongitude(row.decimal(3));
            entry.setLatitude(row.decimal(4));
            entry.setDescription(row.text(5));
            return entry;
        });
        records.forEach(this::create);
        return records.size();
    }
}
