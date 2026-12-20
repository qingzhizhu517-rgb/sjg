package com.sjg.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sjg.dto.CulturalItemRequest;
import com.sjg.dto.PageResult;
import com.sjg.entity.ContentReview;
import com.sjg.entity.CulturalItem;
import com.sjg.exception.BusinessException;
import com.sjg.exception.ContentConflictException;
import com.sjg.exception.ContentNotFoundException;
import com.sjg.mapper.CraftDetailMapper;
import com.sjg.mapper.ContentReviewMapper;
import com.sjg.mapper.CulturalItemMapper;
import com.sjg.mapper.FestivalDetailMapper;
import com.sjg.mapper.FoodOperaDetailMapper;
import com.sjg.mapper.LiteratureDetailMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class CulturalItemService {

    public static final String STATUS_DRAFT = "draft";
    public static final String STATUS_NEEDS_REVIEW = "needs_review";
    public static final String STATUS_PUBLISHED = "published";

    private final CulturalItemMapper itemMapper;
    private final FestivalDetailMapper festivalDetailMapper;
    private final CraftDetailMapper craftDetailMapper;
    private final LiteratureDetailMapper literatureDetailMapper;
    private final FoodOperaDetailMapper foodOperaDetailMapper;
    private final ContentReviewMapper contentReviewMapper;
    private final ContentGovernanceCleanupService governanceCleanup;

    public CulturalItemService(CulturalItemMapper itemMapper,
                               FestivalDetailMapper festivalDetailMapper,
                               CraftDetailMapper craftDetailMapper,
                               LiteratureDetailMapper literatureDetailMapper,
                               FoodOperaDetailMapper foodOperaDetailMapper) {
        this(itemMapper, festivalDetailMapper, craftDetailMapper, literatureDetailMapper,
                foodOperaDetailMapper, null, null);
    }

    // 仅供测试：不带治理清理服务。Spring 只能有一个 @Autowired 构造器，注入走下方 7 参版本。
    public CulturalItemService(CulturalItemMapper itemMapper,
                               FestivalDetailMapper festivalDetailMapper,
                               CraftDetailMapper craftDetailMapper,
                               LiteratureDetailMapper literatureDetailMapper,
                               FoodOperaDetailMapper foodOperaDetailMapper,
                               ContentReviewMapper contentReviewMapper) {
        this(itemMapper, festivalDetailMapper, craftDetailMapper, literatureDetailMapper,
                foodOperaDetailMapper, contentReviewMapper, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public CulturalItemService(CulturalItemMapper itemMapper,
                               FestivalDetailMapper festivalDetailMapper,
                               CraftDetailMapper craftDetailMapper,
                               LiteratureDetailMapper literatureDetailMapper,
                               FoodOperaDetailMapper foodOperaDetailMapper,
                               ContentReviewMapper contentReviewMapper,
                               ContentGovernanceCleanupService governanceCleanup) {
        this.itemMapper = itemMapper;
        this.festivalDetailMapper = festivalDetailMapper;
        this.craftDetailMapper = craftDetailMapper;
        this.literatureDetailMapper = literatureDetailMapper;
        this.foodOperaDetailMapper = foodOperaDetailMapper;
        this.contentReviewMapper = contentReviewMapper;
        this.governanceCleanup = governanceCleanup;
    }

    /**
     * 分页查询。publishedOnly=true 时强制只查已发布（公开端用）。
     */
    public PageResult<CulturalItem> list(int page, int size, String category, String region,
                                         String keyword, String status, boolean publishedOnly) {
        LambdaQueryWrapper<CulturalItem> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(category)) {
            wrapper.eq(CulturalItem::getCategory, category);
        }
        if (StringUtils.hasText(region)) {
            wrapper.eq(CulturalItem::getRegion, region);
        }
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(CulturalItem::getTitle, keyword)
                   .or().like(CulturalItem::getSummary, keyword));
        }
        if (publishedOnly) {
            wrapper.eq(CulturalItem::getStatus, STATUS_PUBLISHED);
            if (contentReviewMapper != null) {
                wrapper.inSql(CulturalItem::getId,
                        "SELECT entity_id FROM content_review WHERE entity_type = 'cultural_item' AND status = 'published'");
            }
        } else if (StringUtils.hasText(status)) {
            wrapper.eq(CulturalItem::getStatus, status);
        }
        wrapper.orderByDesc(CulturalItem::getSortOrder).orderByDesc(CulturalItem::getId);
        Page<CulturalItem> result = itemMapper.selectPage(new Page<>(page, size), wrapper);
        return new PageResult<>(result.getRecords(), result.getTotal(), page, size);
    }

    public CulturalItem getById(Long id) {
        return itemMapper.selectById(id);
    }

    /**
     * 详情合并视图：公共字段 + 按 category JOIN 的扩展字段。
     */
    public Map<String, Object> getDetailView(Long id) {
        CulturalItem item = itemMapper.selectById(id);
        if (item == null) return null;
        Map<String, Object> view = new HashMap<>();
        view.put("item", item);
        if ("festival".equals(item.getCategory())) {
            view.put("detail", festivalDetailMapper.selectById(id));
        } else if ("craft".equals(item.getCategory())) {
            view.put("detail", craftDetailMapper.selectById(id));
        } else if ("literature".equals(item.getCategory())) {
            view.put("detail", literatureDetailMapper.selectById(id));
        } else if ("food_opera".equals(item.getCategory())) {
            view.put("detail", foodOperaDetailMapper.selectById(id));
        }
        return view;
    }

    @Transactional
    public void create(CulturalItemRequest request) {
        CulturalItem item = CulturalItemPatch.validate(request, null);
        item.setStatus("ai".equalsIgnoreCase(item.getSource()) ? STATUS_NEEDS_REVIEW : STATUS_DRAFT);
        item.setCreatedAt(null);
        item.setUpdatedAt(null);
        ContentWrite.requireOne(itemMapper.insert(item));
        saveDetails(item.getId(), request);
        if (governanceCleanup != null) governanceCleanup.ensureNeedsReview("cultural_item", item.getId());
    }

    @Transactional
    public void update(Long id, CulturalItemRequest request) {
        CulturalItem stored = lockItem(id);
        CulturalItem item = CulturalItemPatch.validate(request, stored);
        boolean itemChanged = CulturalItemPatch.update(itemMapper, stored, item);
        boolean detailChanged = saveDetails(id, request);
        if (!itemChanged && !detailChanged) return;
        if (!itemChanged && !STATUS_DRAFT.equals(stored.getStatus())) writeStatus(id, STATUS_DRAFT);
        if (governanceCleanup != null) governanceCleanup.resetReviewForEdit("cultural_item", id);
    }

    private CulturalItem lockItem(Long id) {
        CulturalItem item = ContentWrite.lockById(itemMapper, id);
        if (item == null) throw new ContentNotFoundException("条目不存在");
        return item;
    }

    /** validate 已校验唯一且匹配的详情段，省略时不访问扩展表。 */
    private boolean saveDetails(Long id, CulturalItemRequest request) {
        if (request.getFestivalDetail() != null) {
            return CulturalItemPatch.festival(festivalDetailMapper, id, request.getFestivalDetail());
        } else if (request.getCraftDetail() != null) {
            return CulturalItemPatch.craft(craftDetailMapper, id, request.getCraftDetail());
        } else if (request.getLiteratureDetail() != null) {
            return CulturalItemPatch.literature(literatureDetailMapper, id, request.getLiteratureDetail());
        } else if (request.getFoodOperaDetail() != null) {
            return CulturalItemPatch.foodOpera(foodOperaDetailMapper, id, request.getFoodOperaDetail());
        }
        return false;
    }

    @Transactional
    public void delete(Long id) {
        lockItem(id);
        festivalDetailMapper.deleteById(id);
        craftDetailMapper.deleteById(id);
        literatureDetailMapper.deleteById(id);
        foodOperaDetailMapper.deleteById(id);
        if (governanceCleanup != null) governanceCleanup.deleteEntityReferences("cultural_item", id);
        ContentWrite.requireOne(itemMapper.deleteById(id));
    }

    @Transactional
    public void updateStatus(Long id, String status) {
        CulturalItem stored = lockItem(id);
        if (STATUS_PUBLISHED.equals(status)) {
            ContentReview review = contentReviewMapper == null ? null :
                    contentReviewMapper.selectOne(new LambdaQueryWrapper<ContentReview>()
                            .eq(ContentReview::getEntityType, "cultural_item")
                            .eq(ContentReview::getEntityId, id).last("FOR UPDATE"));
            if (review == null || !ContentReview.PUBLISHED.equals(review.getStatus())) {
                throw new ContentConflictException("请先在内容治理工作台完成发布审核");
            }
        } else if (!STATUS_DRAFT.equals(status)) {
            throw new BusinessException("status 仅支持 draft/published");
        } else if (!STATUS_PUBLISHED.equals(stored.getStatus())) {
            throw new ContentConflictException("条目未发布，无需下架，请刷新列表");
        }
        if (status.equals(stored.getStatus())) return;
        writeStatus(id, status);
        if (STATUS_DRAFT.equals(status) && governanceCleanup != null) {
            governanceCleanup.resetReviewForEdit("cultural_item", id);
        }
    }

    private void writeStatus(Long id, String status) {
        CulturalItem item = new CulturalItem();
        item.setId(id);
        item.setStatus(status);
        ContentWrite.requireOne(itemMapper.updateById(item));
    }

    /**
     * 各类别已发布条目数（首页聚合入口与数据大屏用）。
     * 传 region 时只统计属于该区域的条目（NULL 区域 = 全域性内容，不计入单城口径）。
     */
    public List<Map<String, Object>> categoryStats(String region) {
        String[] categories = {"festival", "craft", "literature", "food_opera"};
        List<Map<String, Object>> stats = new ArrayList<>();
        for (String category : categories) {
            LambdaQueryWrapper<CulturalItem> wrapper = new LambdaQueryWrapper<CulturalItem>()
                    .eq(CulturalItem::getCategory, category)
                    .eq(CulturalItem::getStatus, STATUS_PUBLISHED)
                    // 治理门禁：仅统计内容治理工作台已发布的条目，与公开列表口径一致
                    .apply(contentReviewMapper != null,
                            "id IN (SELECT entity_id FROM content_review WHERE entity_type = 'cultural_item' AND status = 'published')");
            if (StringUtils.hasText(region)) {
                wrapper.eq(CulturalItem::getRegion, region);
            }
            stats.add(Map.of("category", category, "count", itemMapper.selectCount(wrapper)));
        }
        return stats;
    }
}
