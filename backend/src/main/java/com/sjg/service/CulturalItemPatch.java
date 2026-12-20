package com.sjg.service;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sjg.dto.CulturalItemRequest;
import com.sjg.entity.CraftDetail;
import com.sjg.entity.CulturalItem;
import com.sjg.entity.FestivalDetail;
import com.sjg.entity.FoodOperaDetail;
import com.sjg.entity.LiteratureDetail;
import com.sjg.exception.BusinessException;
import com.sjg.exception.ContentConflictException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.util.StringUtils;

import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** 兼容原有表单。只写本次给出的可编辑字段，详情缺省或空白时保留原值。 */
final class CulturalItemPatch {
    private static final Set<String> CATEGORIES = Set.of("festival", "craft", "literature", "food_opera");

    private CulturalItemPatch() {}

    static CulturalItem validate(CulturalItemRequest request, CulturalItem stored) {
        if (request == null || request.getItem() == null) throw new BusinessException("item 不能为空");
        CulturalItem item = request.getItem();
        Long id = stored == null ? null : stored.getId();
        String category = item.getCategory();
        if (category == null || !CATEGORIES.contains(category)) throw new BusinessException("请选择有效的文化类别");
        ContentWrite.validateId(id, item.getId());
        ContentWrite.validateTitle(id, item.getTitle());
        validateDetail(id, category, "festival", request.getFestivalDetail(), FestivalDetail::getItemId);
        validateDetail(id, category, "craft", request.getCraftDetail(), CraftDetail::getItemId);
        validateDetail(id, category, "literature", request.getLiteratureDetail(), LiteratureDetail::getItemId);
        validateDetail(id, category, "food_opera", request.getFoodOperaDetail(), FoodOperaDetail::getItemId);
        if (stored != null && !category.equals(stored.getCategory())) {
            throw new ContentConflictException("不能在编辑时更改文化类别，请刷新后重试");
        }
        return item;
    }

    private static <T> void validateDetail(Long id, String category, String expected, T detail, Function<T, Long> key) {
        if (detail == null) return;
        if (!expected.equals(category)) throw new BusinessException("扩展信息与文化类别不匹配");
        ContentWrite.validateId(id, key.apply(detail));
    }

    static boolean update(BaseMapper<CulturalItem> mapper, CulturalItem stored, CulturalItem item) {
        CulturalItem values = new CulturalItem();
        values.setId(stored.getId());
        var patch = new Fields<>(stored, item, values);
        patch.copy(CulturalItem::getTitle, CulturalItem::setTitle);
        patch.copyOptional(CulturalItem::getSummary, CulturalItem::setSummary);
        patch.copy(CulturalItem::getContent, CulturalItem::setContent);
        patch.copyOptional(CulturalItem::getRegion, CulturalItem::setRegion);
        patch.copy(CulturalItem::getImageUrl, CulturalItem::setImageUrl);
        patch.copy(CulturalItem::getImageAnimeUrl, CulturalItem::setImageAnimeUrl);
        patch.copy(CulturalItem::getTags, CulturalItem::setTags);
        patch.copy(CulturalItem::getSortOrder, CulturalItem::setSortOrder);
        if (!patch.changed) return false;
        values.setStatus(CulturalItemService.STATUS_DRAFT);
        ContentWrite.requireOne(mapper.updateById(values));
        return true;
    }

    static boolean festival(BaseMapper<FestivalDetail> mapper, Long id, FestivalDetail input) {
        var patch = new Fields<>(mapper.selectById(id), input, new FestivalDetail());
        patch.copy(FestivalDetail::getFestivalDate, FestivalDetail::setFestivalDate);
        patch.copy(FestivalDetail::getOrigin, FestivalDetail::setOrigin);
        patch.copy(FestivalDetail::getCustoms, FestivalDetail::setCustoms);
        patch.copy(FestivalDetail::getFood, FestivalDetail::setFood);
        return patch.saveDetail(mapper, id, FestivalDetail::setItemId);
    }

    static boolean craft(BaseMapper<CraftDetail> mapper, Long id, CraftDetail input) {
        var patch = new Fields<>(mapper.selectById(id), input, new CraftDetail());
        patch.copy(CraftDetail::getCraftCategory, CraftDetail::setCraftCategory);
        patch.copy(CraftDetail::getMaterials, CraftDetail::setMaterials);
        patch.copy(CraftDetail::getTools, CraftDetail::setTools);
        patch.copy(CraftDetail::getProcess, CraftDetail::setProcess);
        patch.copy(CraftDetail::getInheritors, CraftDetail::setInheritors);
        patch.copy(CraftDetail::getRepresentativeWorks, CraftDetail::setRepresentativeWorks);
        patch.copy(CraftDetail::getDifficultyLevel, CraftDetail::setDifficultyLevel);
        patch.copy(CraftDetail::getLearningResources, CraftDetail::setLearningResources);
        return patch.saveDetail(mapper, id, CraftDetail::setItemId);
    }

    static boolean literature(BaseMapper<LiteratureDetail> mapper, Long id, LiteratureDetail input) {
        var patch = new Fields<>(mapper.selectById(id), input, new LiteratureDetail());
        patch.copy(LiteratureDetail::getGenre, LiteratureDetail::setGenre);
        patch.copy(LiteratureDetail::getOriginRegion, LiteratureDetail::setOriginRegion);
        patch.copy(LiteratureDetail::getMainCharacters, LiteratureDetail::setMainCharacters);
        patch.copy(LiteratureDetail::getPlotSummary, LiteratureDetail::setPlotSummary);
        patch.copy(LiteratureDetail::getCulturalSignificance, LiteratureDetail::setCulturalSignificance);
        patch.copy(LiteratureDetail::getRelatedScenicSpots, LiteratureDetail::setRelatedScenicSpots);
        patch.copy(LiteratureDetail::getCollectionSource, LiteratureDetail::setCollectionSource);
        return patch.saveDetail(mapper, id, LiteratureDetail::setItemId);
    }

    static boolean foodOpera(BaseMapper<FoodOperaDetail> mapper, Long id, FoodOperaDetail input) {
        var patch = new Fields<>(mapper.selectById(id), input, new FoodOperaDetail());
        patch.copy(FoodOperaDetail::getSubCategory, FoodOperaDetail::setSubCategory);
        patch.copy(FoodOperaDetail::getCuisineType, FoodOperaDetail::setCuisineType);
        patch.copy(FoodOperaDetail::getIngredients, FoodOperaDetail::setIngredients);
        patch.copy(FoodOperaDetail::getPreparationMethod, FoodOperaDetail::setPreparationMethod);
        patch.copy(FoodOperaDetail::getRepresentativeDishes, FoodOperaDetail::setRepresentativeDishes);
        patch.copy(FoodOperaDetail::getHistoricalOrigin, FoodOperaDetail::setHistoricalOrigin);
        patch.copy(FoodOperaDetail::getCurrentStatus, FoodOperaDetail::setCurrentStatus);
        patch.copy(FoodOperaDetail::getPreservationLevel, FoodOperaDetail::setPreservationLevel);
        return patch.saveDetail(mapper, id, FoodOperaDetail::setItemId);
    }

    private static final class Fields<T> {
        private final T stored;
        private final T input;
        private final T values;
        private boolean changed;

        Fields(T stored, T input, T values) {
            this.stored = stored;
            this.input = input;
            this.values = values;
        }

        <V> void copy(Function<T, V> get, BiConsumer<T, V> set) {
            if (get.apply(input) instanceof String text && !StringUtils.hasText(text)) return;
            copyOptional(get, set);
        }

        // 简介和区域允许通过空字符串主动清空。null 仍表示未提交。
        <V> void copyOptional(Function<T, V> get, BiConsumer<T, V> set) {
            V value = get.apply(input);
            if (value == null || (stored != null && Objects.equals(get.apply(stored), value))) return;
            set.accept(values, value);
            changed = true;
        }

        boolean saveDetail(BaseMapper<T> mapper, Long id, BiConsumer<T, Long> setId) {
            if (!changed) return false;
            setId.accept(values, id);
            try {
                ContentWrite.requireOne(stored == null ? mapper.insert(values) : mapper.updateById(values));
                return true;
            } catch (DuplicateKeyException e) {
                throw new ContentConflictException("扩展信息已被其他人添加，请刷新后重试");
            }
        }
    }
}
