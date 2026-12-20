package com.sjg.service;

import com.sjg.dto.CulturalItemRequest;
import com.sjg.entity.CulturalItem;
import com.sjg.mapper.CraftDetailMapper;
import com.sjg.mapper.CulturalItemMapper;
import com.sjg.mapper.FestivalDetailMapper;
import com.sjg.mapper.FoodOperaDetailMapper;
import com.sjg.mapper.LiteratureDetailMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CulturalDetailPreservationTest {
    @ParameterizedTest
    @ValueSource(strings = {"craft", "literature", "food_opera", "festival"})
    void renameWithoutDetailMustNotDeleteAnyExtension(String category) {
        var items = mock(CulturalItemMapper.class);
        var festival = mock(FestivalDetailMapper.class);
        var craft = mock(CraftDetailMapper.class);
        var literature = mock(LiteratureDetailMapper.class);
        var food = mock(FoodOperaDetailMapper.class);
        var service = new CulturalItemService(items, festival, craft, literature, food);
        var old = new CulturalItem();
        old.setId(21L);
        old.setCategory(category);
        old.setTitle("原题");
        when(items.selectOne(any())).thenReturn(old);
        when(items.updateById(any(CulturalItem.class))).thenReturn(1);
        var patch = new CulturalItem();
        patch.setCategory(category);
        patch.setTitle("改名");
        var request = new CulturalItemRequest();
        request.setItem(patch);

        service.update(21L, request);

        verify(items).updateById(any(CulturalItem.class));
        verify(craft, never()).deleteById(21L);
        verify(literature, never()).deleteById(21L);
        verify(food, never()).deleteById(21L);
        verify(festival, never()).deleteById(21L);
    }
}
