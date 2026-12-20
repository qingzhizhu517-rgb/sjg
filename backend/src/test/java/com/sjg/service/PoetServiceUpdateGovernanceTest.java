package com.sjg.service;

import com.sjg.entity.Poet;
import com.sjg.mapper.PoemMapper;
import com.sjg.mapper.PoemEventMapper;
import com.sjg.mapper.PoetMapper;
import com.sjg.mapper.PoetRelationMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PoetServiceUpdateGovernanceTest {
    @Test
    void avatarAppendUsesLatestImagesAndUpdatesOnlyThatColumn() throws Exception {
        PoetMapper mapper = mock(PoetMapper.class);
        OssService storage = mock(OssService.class);
        var cleanup = mock(ContentGovernanceCleanupService.class);
        PoetService service = new PoetService(mapper, storage, mock(PoemMapper.class),
                mock(PoetRelationMapper.class), cleanup, mock(PoemEventMapper.class));
        Poet first = new Poet();
        first.setId(41L);
        first.setName("原名");
        Poet locked = new Poet();
        locked.setId(41L);
        locked.setName("已订正");
        locked.setAvatarUrl("[\"earlier.png\"]");
        var file = new org.springframework.mock.web.MockMultipartFile("file", "a.png", "image/png", new byte[]{1});
        when(mapper.selectById(41L)).thenReturn(first);
        when(mapper.selectOne(any())).thenReturn(locked);
        when(mapper.updateById(any(Poet.class))).thenReturn(1);
        when(storage.upload(file, "poets")).thenReturn("next.png");
        service.updateAvatar(41L, file, "avatar", "append");
        verify(mapper).updateById(argThat((Poet p) -> p.getId().equals(41L) && p.getName() == null
                && "[\"earlier.png\",\"next.png\"]".equals(p.getAvatarUrl())));
        verify(cleanup).resetReviewForEdit("poet", 41L);
    }

    @Test
    void updateMissingPoetFailsWithoutCreatingGovernanceRecord() {
        PoetMapper poetMapper = mock(PoetMapper.class);
        ContentGovernanceCleanupService cleanup = mock(ContentGovernanceCleanupService.class);
        PoetService service = new PoetService(poetMapper, mock(OssService.class), mock(PoemMapper.class),
                mock(PoetRelationMapper.class), cleanup, mock(PoemEventMapper.class));

        assertThrows(IllegalArgumentException.class, () -> service.update(404L, new Poet()));

        verify(poetMapper, never()).updateById(any(com.sjg.entity.Poet.class));
        verifyNoInteractions(cleanup);
    }
}
