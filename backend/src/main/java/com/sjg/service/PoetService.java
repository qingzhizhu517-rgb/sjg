package com.sjg.service;

import com.sjg.exception.BusinessException;
import com.sjg.exception.ContentNotFoundException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sjg.dto.PageResult;
import com.sjg.entity.Poet;
import com.sjg.entity.Poem;
import com.sjg.entity.PoemEvent;
import com.sjg.entity.PoetRelation;
import com.sjg.mapper.PoetMapper;
import com.sjg.mapper.PoemMapper;
import com.sjg.mapper.PoemEventMapper;
import com.sjg.mapper.PoetRelationMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Collectors;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.type.TypeReference;
import com.sjg.util.PoetCompletenessCalculator;

@Service
public class PoetService {

    private final PoetMapper poetMapper;
    private final OssService ossService;
    private final PoemMapper poemMapper;
    private final PoetRelationMapper poetRelationMapper;
    private final PoemEventMapper poemEventMapper;
    private final ContentGovernanceCleanupService governanceCleanup;

    public PoetService(PoetMapper poetMapper, OssService ossService, PoemMapper poemMapper,
                       PoetRelationMapper poetRelationMapper, ContentGovernanceCleanupService governanceCleanup,
                       PoemEventMapper poemEventMapper) {
        this.poemEventMapper = poemEventMapper;
        this.poetMapper = poetMapper;
        this.ossService = ossService;
        this.poemMapper = poemMapper;
        this.poetRelationMapper = poetRelationMapper;
        this.governanceCleanup = governanceCleanup;
    }

    public PageResult<Poet> list(int page, int size, String keyword) {
        return list(page, size, keyword, null);
    }

    public PageResult<Poet> listPublished(int page, int size, String keyword, String region) {
        return listInternal(page, size, keyword, region, true);
    }

    /**
     * 分页查询（可选按区域：籍贯或生平提及该城）。
     * 用于「每城文化页」的本城名士聚合。
     */
    public PageResult<Poet> list(int page, int size, String keyword, String region) {
        return listInternal(page, size, keyword, region, false);
    }

    private PageResult<Poet> listInternal(int page, int size, String keyword, String region,
                                          boolean publishedOnly) {
        LambdaQueryWrapper<Poet> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(Poet::getName, keyword)
                   .or().like(Poet::getBirthplace, keyword));
        }
        if (StringUtils.hasText(region)) {
            wrapper.and(w -> w.like(Poet::getBirthplace, region)
                   .or().like(Poet::getBiography, region));
        }
        if (publishedOnly) {
            wrapper.inSql(Poet::getId,
                    "SELECT entity_id FROM content_review WHERE entity_type = 'poet' AND status = 'published'");
        }
        wrapper.orderByDesc(Poet::getId);
        Page<Poet> result = poetMapper.selectPage(new Page<>(page, size), wrapper);
        List<Poet> poets = result.getRecords();
        enrichCompleteness(poets, publishedOnly);
        return new PageResult<>(poets, result.getTotal(), page, size);
    }

    /** 批量回填完整度分: 一次查出本页诗人关联诗数, 逐人计算。 */
    private void enrichCompleteness(List<Poet> poets, boolean publishedOnly) {
        if (poets == null || poets.isEmpty()) return;
        List<Long> ids = poets.stream().map(Poet::getId).collect(Collectors.toList());
        LambdaQueryWrapper<Poem> poemWrapper = new LambdaQueryWrapper<Poem>().in(Poem::getPoetId, ids);
        if (publishedOnly) {
            poemWrapper.inSql(Poem::getId,
                    "SELECT entity_id FROM content_review WHERE entity_type = 'poem' AND status = 'published'");
        }
        List<Poem> poems = poemMapper.selectList(poemWrapper);
        Map<Long, Long> countById = poems.stream()
            .collect(Collectors.groupingBy(Poem::getPoetId, Collectors.counting()));
        for (Poet p : poets) {
            int pc = countById.getOrDefault(p.getId(), 0L).intValue();
            p.setCompleteness(PoetCompletenessCalculator.compute(p, pc));
        }
    }

    public Poet getById(Long id) {
        return poetMapper.selectById(id);
    }

    @Transactional
    public void create(Poet poet) {
        ContentWrite.validateId(null, poet.getId());
        ContentWrite.validateTitle(null, poet.getName());
        poet.setCreatedAt(null);
        poet.setUpdatedAt(null);
        ContentWrite.requireOne(poetMapper.insert(poet));
        if (governanceCleanup != null) governanceCleanup.ensureNeedsReview("poet", poet.getId());
    }

    @Transactional
    public void update(Long id, Poet poet) {
        if (id == null || id <= 0 || poetMapper.selectById(id) == null) {
            throw new ContentNotFoundException("诗人不存在");
        }
        if (poet == null) throw new IllegalArgumentException("诗人不能为空");
        ContentWrite.validateId(id, poet.getId());
        ContentWrite.validateTitle(id, poet.getName());
        poet.setId(id);
        poet.setCreatedAt(null);
        poet.setUpdatedAt(null);
        ContentWrite.requireOne(poetMapper.updateById(poet));
        if (governanceCleanup != null) governanceCleanup.resetReviewForEdit("poet", id);
    }

    /** 只删除本次锁定的关系、诗词及其治理记录。共用的事件、来源文献和其他诗人不动。 */
    @Transactional
    public void delete(Long id) {
        if (ContentWrite.lockById(poetMapper, id) == null) throw new ContentNotFoundException("诗人不存在");
        List<Long> poemIds = poemMapper.selectList(new LambdaQueryWrapper<Poem>()
                .select(Poem::getId).eq(Poem::getPoetId, id).orderByAsc(Poem::getId).last("FOR UPDATE"))
                .stream().map(Poem::getId).toList();
        List<Long> relationIds = poetRelationMapper.selectList(new LambdaQueryWrapper<PoetRelation>()
                .select(PoetRelation::getId)
                .eq(PoetRelation::getPoetAId, id).or().eq(PoetRelation::getPoetBId, id)
                .orderByAsc(PoetRelation::getId).last("FOR UPDATE"))
                .stream().map(PoetRelation::getId).toList();
        if (!relationIds.isEmpty()) {
            governanceCleanup.deleteEntityReferences("poet_relation", relationIds);
            poetRelationMapper.delete(new LambdaQueryWrapper<PoetRelation>().in(PoetRelation::getId, relationIds));
        }
        governanceCleanup.deleteEntityReferences("poet", id);
        if (!poemIds.isEmpty()) {
            poemEventMapper.delete(new LambdaQueryWrapper<PoemEvent>().in(PoemEvent::getPoemId, poemIds));
            governanceCleanup.deletePoems(poemIds);
            poemMapper.delete(new LambdaQueryWrapper<Poem>().in(Poem::getId, poemIds));
        }
        ContentWrite.requireOne(poetMapper.deleteById(id));
    }

    /**
     * 上传诗人图片并更新诗人信息
     * @param id 诗人ID
     * @param file 图片文件
     * @param type 图片类型 (avatar 或 avatarAnime)
     * @param mode 更新模式 (replace 或 append)
     * @return 包含新图片URL和更新后诗人实体的Map
     */
    @Transactional
    public Map<String, Object> updateAvatar(Long id, MultipartFile file, String type, String mode) throws IOException {
        if (poetMapper.selectById(id) == null) throw new ContentNotFoundException("诗人不存在");
        boolean isAnime = "avatarAnime".equalsIgnoreCase(type) || "anime".equalsIgnoreCase(type);
        if (!isAnime && !"avatar".equalsIgnoreCase(type)) throw new BusinessException("头像类型不正确");
        if (!"append".equalsIgnoreCase(mode) && !"replace".equalsIgnoreCase(mode)) {
            throw new BusinessException("请选择追加或替换头像");
        }
        String url = ossService.upload(file, isAnime ? "poets/anime" : "poets");

        // 上传期间不持有行锁。完成后按最新记录追加，避免覆盖并发编辑的资料。
        Poet poet = ContentWrite.lockById(poetMapper, id);
        if (poet == null) throw new ContentNotFoundException("诗人不存在");

        // 更新图片的 JSON 数组
        String currentJson = isAnime ? poet.getAvatarAnimeUrl() : poet.getAvatarUrl();
        List<String> urls = new ArrayList<>();

        if ("append".equalsIgnoreCase(mode)) {
            // 解析已有的 JSON 数组
            if (StringUtils.hasText(currentJson)) {
                try {
                    ObjectMapper mapper = new ObjectMapper();
                    List<String> existing = mapper.readValue(currentJson, new TypeReference<List<String>>() {});
                    if (existing != null) {
                        urls.addAll(existing);
                    }
                } catch (Exception e) {
                    // 如果解析失败，说明可能不是合法的 JSON 数组，尝试当成单字符串处理
                    urls.add(currentJson);
                }
            }
        }

        // 添加新上传的 URL
        urls.add(url);

        // 序列化回 JSON 数组
        ObjectMapper mapper = new ObjectMapper();
        String newJson = mapper.writeValueAsString(urls);

        Poet patch = new Poet();
        patch.setId(id);
        if (isAnime) {
            patch.setAvatarAnimeUrl(newJson);
            poet.setAvatarAnimeUrl(newJson);
        } else {
            patch.setAvatarUrl(newJson);
            poet.setAvatarUrl(newJson);
        }
        ContentWrite.requireOne(poetMapper.updateById(patch));
        if (governanceCleanup != null) governanceCleanup.resetReviewForEdit("poet", id);

        // 返回结果，包含新增的 URL，最新的完整 URL 数组，以及更新后的诗人实体
        Map<String, Object> result = new HashMap<>();
        result.put("url", url);
        result.put("urls", urls);
        result.put("poet", poet);
        return result;
    }

    @Transactional
    public int importFromExcel(MultipartFile file) {
        var records = SpreadsheetRow.read(file, row -> {
            Poet entry = new Poet();
            entry.setName(row.text(0));
            entry.setDynastyId(row.id(1));
            entry.setBirthYear(row.year(2));
            entry.setDeathYear(row.year(3));
            entry.setBirthplace(row.text(4));
            entry.setBiography(row.text(5));
            entry.setStyle(row.text(6));
            return entry;
        });
        records.forEach(this::create);
        return records.size();
    }
}
