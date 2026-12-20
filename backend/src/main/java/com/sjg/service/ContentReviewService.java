package com.sjg.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sjg.dto.PageResult;
import com.sjg.dto.SourceSummary;
import com.sjg.entity.ContentReview;
import com.sjg.entity.ContentSourceLink;
import com.sjg.entity.CulturalItem;
import com.sjg.entity.SourceDocument;
import com.sjg.mapper.ContentReviewMapper;
import com.sjg.mapper.ContentSourceLinkMapper;
import com.sjg.mapper.CulturalItemMapper;
import com.sjg.mapper.DynastyMapper;
import com.sjg.mapper.EventMapper;
import com.sjg.mapper.PoemAnalysisMapper;
import com.sjg.mapper.PoemMapper;
import com.sjg.mapper.PoetMapper;
import com.sjg.mapper.PoetRelationMapper;
import com.sjg.mapper.ScenicSpotMapper;
import com.sjg.mapper.SourceDocumentMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ContentReviewService {

    private static final Set<String> ENTITY_TYPES = Set.of(
            "dynasty", "poem", "poet", "scenic_spot", "event", "cultural_item", "poem_analysis",
            "poet_relation");

    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            ContentReview.DRAFT, Set.of(ContentReview.NEEDS_REVIEW),
            ContentReview.NEEDS_REVIEW, Set.of(ContentReview.APPROVED),
            ContentReview.APPROVED, Set.of(ContentReview.PUBLISHED),
            ContentReview.PUBLISHED, Set.of(ContentReview.ARCHIVED));

    private final ContentReviewMapper reviewMapper;
    private final SourceDocumentMapper sourceDocumentMapper;
    private final ContentSourceLinkMapper sourceLinkMapper;
    private final DynastyMapper dynastyMapper;
    private final PoemMapper poemMapper;
    private final PoetMapper poetMapper;
    private final ScenicSpotMapper scenicSpotMapper;
    private final EventMapper eventMapper;
    private final CulturalItemMapper culturalItemMapper;
    private final PoemAnalysisMapper poemAnalysisMapper;
    private final PoetRelationMapper poetRelationMapper;

    public ContentReviewService(ContentReviewMapper reviewMapper,
                                SourceDocumentMapper sourceDocumentMapper,
                                ContentSourceLinkMapper sourceLinkMapper,
                                DynastyMapper dynastyMapper,
                                PoemMapper poemMapper,
                                PoetMapper poetMapper,
                                ScenicSpotMapper scenicSpotMapper,
                                EventMapper eventMapper,
                                CulturalItemMapper culturalItemMapper,
                                PoemAnalysisMapper poemAnalysisMapper) {
        this(reviewMapper, sourceDocumentMapper, sourceLinkMapper, dynastyMapper, poemMapper, poetMapper,
                scenicSpotMapper, eventMapper, culturalItemMapper, poemAnalysisMapper, null);
    }

    @Autowired
    public ContentReviewService(ContentReviewMapper reviewMapper,
                                SourceDocumentMapper sourceDocumentMapper,
                                ContentSourceLinkMapper sourceLinkMapper,
                                DynastyMapper dynastyMapper,
                                PoemMapper poemMapper,
                                PoetMapper poetMapper,
                                ScenicSpotMapper scenicSpotMapper,
                                EventMapper eventMapper,
                                CulturalItemMapper culturalItemMapper,
                                PoemAnalysisMapper poemAnalysisMapper,
                                PoetRelationMapper poetRelationMapper) {
        this.reviewMapper = reviewMapper;
        this.sourceDocumentMapper = sourceDocumentMapper;
        this.sourceLinkMapper = sourceLinkMapper;
        this.dynastyMapper = dynastyMapper;
        this.poemMapper = poemMapper;
        this.poetMapper = poetMapper;
        this.scenicSpotMapper = scenicSpotMapper;
        this.eventMapper = eventMapper;
        this.culturalItemMapper = culturalItemMapper;
        this.poemAnalysisMapper = poemAnalysisMapper;
        this.poetRelationMapper = poetRelationMapper;
    }

    /** 保留给不需要业务实体校验的轻量单元测试和兼容调用。 */
    public ContentReviewService(ContentReviewMapper reviewMapper,
                                SourceDocumentMapper sourceDocumentMapper,
                                ContentSourceLinkMapper sourceLinkMapper) {
        this(reviewMapper, sourceDocumentMapper, sourceLinkMapper,
                null, null, null, null, null, null, null);
    }

    public PageResult<ContentReview> listReviews(int page, int size,
                                                 String entityType, String status) {
        LambdaQueryWrapper<ContentReview> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(entityType)) wrapper.eq(ContentReview::getEntityType, normalizeEntityType(entityType));
        if (StringUtils.hasText(status)) wrapper.eq(ContentReview::getStatus, status.trim());
        wrapper.orderByDesc(ContentReview::getUpdatedAt).orderByDesc(ContentReview::getId);
        Page<ContentReview> result = reviewMapper.selectPage(new Page<>(page, size), wrapper);
        return new PageResult<>(result.getRecords(), result.getTotal(), page, size);
    }

    public ContentReview getReview(String entityType, Long entityId) {
        return reviewMapper.selectOne(new LambdaQueryWrapper<ContentReview>()
                .eq(ContentReview::getEntityType, normalizeEntityType(entityType))
                .eq(ContentReview::getEntityId, requireEntityId(entityId)));
    }

    public List<SourceSummary> listSourceSummaries(String entityType, Long entityId) {
        String normalizedType = normalizeEntityType(entityType);
        long validEntityId = requireEntityId(entityId);
        List<ContentSourceLink> links = sourceLinkMapper.selectList(
                new LambdaQueryWrapper<ContentSourceLink>()
                        .eq(ContentSourceLink::getEntityType, normalizedType)
                        .eq(ContentSourceLink::getEntityId, validEntityId)
                        .orderByAsc(ContentSourceLink::getId));
        ContentReview review = getReview(normalizedType, validEntityId);
        String reviewStatus = review == null ? null : review.getStatus();
        List<SourceSummary> summaries = new ArrayList<>();
        for (ContentSourceLink link : links) {
            SourceDocument source = sourceDocumentMapper.selectById(link.getSourceDocumentId());
            if (source == null) continue;
            SourceSummary summary = new SourceSummary();
            summary.setSourceId(source.getId());
            summary.setTitle(source.getTitle());
            summary.setAuthorOrg(source.getAuthorOrg());
            summary.setPublicationYear(source.getPublicationYear());
            summary.setUrl(source.getUrl());
            summary.setCitation(source.getCitation());
            summary.setLocator(link.getLocator());
            summary.setQuote(link.getQuote());
            summary.setNote(link.getNote());
            summary.setReviewStatus(reviewStatus);
            summaries.add(summary);
        }
        return summaries;
    }

    @Transactional
    public ContentReview transition(String entityType, Long entityId, String targetStatus,
                                    Long reviewerId, String reviewNote) {
        String normalizedType = normalizeEntityType(entityType);
        long validEntityId = requireEntityId(entityId);
        if (!StringUtils.hasText(targetStatus)) throw new IllegalArgumentException("status 不能为空");
        ContentReview current = lockReview(normalizedType, validEntityId);
        return applyTransition(current, normalizedType, validEntityId, targetStatus.trim(), reviewerId, reviewNote, false);
    }

    private ContentReview lockReview(String type, long entityId) {
        lockEntity(type, entityId);
        return reviewMapper.selectOne(new LambdaQueryWrapper<ContentReview>()
                .eq(ContentReview::getEntityType, type)
                .eq(ContentReview::getEntityId, entityId).last("FOR UPDATE"));
    }

    private boolean hasSource(String type, long entityId) {
        return sourceLinkMapper == null || sourceLinkMapper.selectOne(new LambdaQueryWrapper<ContentSourceLink>()
                .eq(ContentSourceLink::getEntityType, type)
                .eq(ContentSourceLink::getEntityId, entityId).last("LIMIT 1 FOR UPDATE")) != null;
    }

    private ContentReview applyTransition(ContentReview current, String normalizedType, long validEntityId,
                                          String target, Long reviewerId, String reviewNote, boolean allowUnreferenced) {
        if (current == null) {
            if (!ContentReview.NEEDS_REVIEW.equals(target)) {
                throw new IllegalStateException("不存在审核记录的实体只能创建为 needs_review");
            }
            current = new ContentReview();
            current.setEntityType(normalizedType);
            current.setEntityId(validEntityId);
            current.setStatus(ContentReview.NEEDS_REVIEW);
            current.setCreatedAt(LocalDateTime.now());
            applyReviewMetadata(current, reviewerId, reviewNote);
            ContentWrite.requireOne(reviewMapper.insert(current));
            return current;
        }

        String currentStatus = StringUtils.hasText(current.getStatus())
                ? current.getStatus() : ContentReview.DRAFT;
        if (!ALLOWED_TRANSITIONS.getOrDefault(currentStatus, Set.of()).contains(target)) {
            throw new IllegalStateException("不允许从 " + currentStatus + " 转为 " + target);
        }
        if (ContentReview.PUBLISHED.equals(target) && !allowUnreferenced && !hasSource(normalizedType, validEntityId)) {
            throw new IllegalStateException("实体至少需要一条来源关联才能发布");
        }
        current.setStatus(target);
        applyReviewMetadata(current, reviewerId, reviewNote);
        if (reviewMapper.updateById(current) != 1) {
            throw new IllegalStateException("审核记录已变更，请刷新队列后重试");
        }
        syncLegacyCulturalStatus(normalizedType, validEntityId, target);
        return current;
    }

    /** 锁定审核记录，原子完成通过和发布。失败时包括approved中间态在内全部回滚。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ContentReview approveAndPublish(Long reviewId, Long reviewerId, String reviewNote) {
        return approveAndPublish(reviewId, reviewerId, reviewNote, false);
    }

    /** 显式允许来源待补充发布；保存审计备注，但不创建虚构来源。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ContentReview approveAndPublish(Long reviewId, Long reviewerId, String reviewNote,
                                          boolean allowUnreferenced) {
        if (reviewId == null || reviewId <= 0) throw new IllegalArgumentException("审核记录ID必须为正数");
        // 第一次读取只定位业务实体。加锁后复核审核主键和状态，避免按旧队列误审重建的记录。
        ContentReview key = reviewMapper.selectById(reviewId);
        if (key == null) throw new IllegalArgumentException("审核记录不存在");
        String type = normalizeEntityType(key.getEntityType());
        long id = requireEntityId(key.getEntityId());
        ContentReview current = lockReview(type, id);
        if (current == null || !reviewId.equals(current.getId()) || !ContentReview.NEEDS_REVIEW.equals(current.getStatus())) {
            throw new IllegalStateException("记录已不处于待审核状态，请刷新队列");
        }
        String note = allowUnreferenced && !hasSource(type, id)
                ? "[来源待补充] " + (reviewNote == null ? "" : reviewNote.trim()) : reviewNote;
        applyTransition(current, type, id, ContentReview.APPROVED, reviewerId, note, false);
        return applyTransition(current, type, id, ContentReview.PUBLISHED, reviewerId, note, allowUnreferenced);
    }

    /**
     * cultural_item 早期版本还保留独立 status 字段。审核工作台是新的权威入口，
     * 因此在发布/归档时同步旧字段，避免管理端与公开端出现状态分裂。
     */
    private void syncLegacyCulturalStatus(String entityType, long entityId, String reviewStatus) {
        if (culturalItemMapper == null || !"cultural_item".equals(entityType)) return;
        if (ContentReview.PUBLISHED.equals(reviewStatus)) {
            CulturalItem item = new CulturalItem();
            item.setId(entityId);
            item.setStatus(CulturalItemService.STATUS_PUBLISHED);
            if (culturalItemMapper.updateById(item) != 1) {
                throw new IllegalStateException("文化条目已变更，请刷新队列后重试");
            }
        } else if (ContentReview.ARCHIVED.equals(reviewStatus)) {
            CulturalItem item = new CulturalItem();
            item.setId(entityId);
            item.setStatus(CulturalItemService.STATUS_DRAFT);
            if (culturalItemMapper.updateById(item) != 1) {
                throw new IllegalStateException("文化条目已变更，请刷新队列后重试");
            }
        }
    }

    public PageResult<SourceDocument> listSources(int page, int size, String keyword) {
        LambdaQueryWrapper<SourceDocument> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.like(SourceDocument::getTitle, keyword.trim())
                    .or().like(SourceDocument::getAuthorOrg, keyword.trim());
        }
        wrapper.orderByDesc(SourceDocument::getUpdatedAt).orderByDesc(SourceDocument::getId);
        Page<SourceDocument> result = sourceDocumentMapper.selectPage(new Page<>(page, size), wrapper);
        return new PageResult<>(result.getRecords(), result.getTotal(), page, size);
    }

    @Transactional
    public SourceDocument createSource(SourceDocument source) {
        if (source == null || !StringUtils.hasText(source.getTitle())) {
            throw new IllegalArgumentException("来源标题不能为空");
        }
        ContentWrite.validateId(null, source.getId());
        source.setTitle(source.getTitle().trim());
        source.setCreatedAt(null);
        source.setUpdatedAt(null);
        ContentWrite.requireOne(sourceDocumentMapper.insert(source));
        return source;
    }

    @Transactional
    public SourceDocument updateSource(Long id, SourceDocument incoming) {
        if (id == null || id <= 0) throw new IllegalArgumentException("sourceId 必须为正数");
        SourceDocument current = ContentWrite.lockById(sourceDocumentMapper, id);
        if (current == null) throw new IllegalArgumentException("来源文献不存在");
        if (incoming == null || !StringUtils.hasText(incoming.getTitle())) {
            throw new IllegalArgumentException("来源标题不能为空");
        }
        ContentWrite.validateId(id, incoming.getId());
        incoming.setId(id);
        incoming.setTitle(incoming.getTitle().trim());
        incoming.setCreatedAt(current.getCreatedAt());
        incoming.setUpdatedAt(LocalDateTime.now());
        ContentWrite.requireOne(sourceDocumentMapper.updateById(incoming));
        return incoming;
    }

    @Transactional
    public ContentSourceLink linkSource(ContentSourceLink link) {
        if (link == null) throw new IllegalArgumentException("来源关联不能为空");
        link.setEntityType(normalizeEntityType(link.getEntityType()));
        link.setEntityId(requireEntityId(link.getEntityId()));
        if (link.getSourceDocumentId() == null || link.getSourceDocumentId() <= 0) {
            throw new IllegalArgumentException("sourceDocumentId 必须为正数");
        }
        if (sourceDocumentMapper.selectById(link.getSourceDocumentId()) == null) {
            throw new IllegalArgumentException("来源文献不存在");
        }
        ContentWrite.validateId(null, link.getId());
        lockEntity(link.getEntityType(), link.getEntityId());
        String locator = StringUtils.hasText(link.getLocator()) ? link.getLocator().strip() : null;
        link.setLocator(locator);
        var query = new LambdaQueryWrapper<ContentSourceLink>()
                .eq(ContentSourceLink::getEntityType, link.getEntityType())
                .eq(ContentSourceLink::getEntityId, link.getEntityId())
                .eq(ContentSourceLink::getSourceDocumentId, link.getSourceDocumentId());
        // 组合唯一键允许多个 NULL。兼容历史空串，在实体锁内用当前读检查。
        if (locator == null) query.apply("NULLIF(TRIM(locator), '') IS NULL");
        else query.apply("TRIM(locator) = {0}", locator);
        if (sourceLinkMapper.selectOne(query.last("LIMIT 1 FOR UPDATE")) != null) {
            throw new IllegalArgumentException("该实体与来源已存在相同定位的关联");
        }
        link.setCreatedAt(null);
        ContentWrite.requireOne(sourceLinkMapper.insert(link));
        return link;
    }

    private void lockEntity(String entityType, Long entityId) {
        if (dynastyMapper == null) return;
        boolean exists = switch (entityType) {
            case "dynasty" -> ContentWrite.lockById(dynastyMapper, entityId) != null;
            case "poem" -> ContentWrite.lockById(poemMapper, entityId) != null;
            case "poet" -> ContentWrite.lockById(poetMapper, entityId) != null;
            case "scenic_spot" -> ContentWrite.lockById(scenicSpotMapper, entityId) != null;
            case "event" -> ContentWrite.lockById(eventMapper, entityId) != null;
            case "cultural_item" -> ContentWrite.lockById(culturalItemMapper, entityId) != null;
            case "poem_analysis" -> ContentWrite.lockById(poemAnalysisMapper, entityId) != null;
            case "poet_relation" -> poetRelationMapper != null && ContentWrite.lockById(poetRelationMapper, entityId) != null;
            default -> throw new IllegalArgumentException("不支持的实体类型: " + entityType);
        };
        if (!exists) throw new IllegalArgumentException("实体不存在：" + entityType + " " + entityId);
    }

    private void applyReviewMetadata(ContentReview review, Long reviewerId, String reviewNote) {
        review.setReviewerId(reviewerId);
        review.setReviewedAt(LocalDateTime.now());
        review.setUpdatedAt(review.getReviewedAt());
        review.setReviewNote(StringUtils.hasText(reviewNote) ? reviewNote.trim() : null);
    }

    private String normalizeEntityType(String entityType) {
        if (!StringUtils.hasText(entityType)) {
            throw new IllegalArgumentException("不支持的实体类型: " + entityType);
        }
        String normalized = entityType.trim().toLowerCase();
        if ("relation".equals(normalized)) normalized = "poet_relation";
        if (!ENTITY_TYPES.contains(normalized)) {
            throw new IllegalArgumentException("不支持的实体类型: " + entityType);
        }
        return normalized;
    }

    private long requireEntityId(Long entityId) {
        if (entityId == null || entityId <= 0) throw new IllegalArgumentException("entityId 必须为正数");
        return entityId;
    }
}
