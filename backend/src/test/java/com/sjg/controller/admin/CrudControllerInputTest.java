package com.sjg.controller.admin;

import com.sjg.dto.Result;
import com.sjg.config.GlobalExceptionHandler;
import com.sjg.service.PoemAnalysisService;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.sjg.entity.Event;
import com.sjg.entity.Poem;
import com.sjg.entity.Poet;
import com.sjg.entity.ScenicSpot;
import com.sjg.service.EventService;
import com.sjg.service.PoemService;
import com.sjg.service.PoetService;
import com.sjg.service.SpotService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.mockito.Mockito.*;

class CrudControllerInputTest {

    @Test
    void poemCreateRejectsEmptyRequestBody() {
        PoemService service = mock(PoemService.class);
        PoemController controller = new PoemController(service);

        ResponseEntity<Result<Map<String, String>>> response = controller.create(null);

        assertBadRequest(response, "诗词不能为空");
        verifyNoInteractions(service);
    }

    @Test
    void poetUpdateRejectsEmptyRequestBody() {
        PoetService service = mock(PoetService.class);
        PoetController controller = new PoetController(service);

        ResponseEntity<Result<Map<String, String>>> response = controller.update(7L, null);

        assertBadRequest(response, "诗人不能为空");
        verifyNoInteractions(service);
    }

    @Test
    void spotCreateRejectsEmptyRequestBody() {
        SpotService service = mock(SpotService.class);
        SpotController controller = new SpotController(service);

        ResponseEntity<Result<Map<String, String>>> response = controller.create(null);

        assertBadRequest(response, "景点不能为空");
        verifyNoInteractions(service);
    }

    @Test
    void eventUpdateRejectsEmptyRequestBody() {
        EventService service = mock(EventService.class);
        EventController controller = new EventController(service);

        ResponseEntity<Result<Map<String, String>>> response = controller.update(7L, null);

        assertBadRequest(response, "事件不能为空");
        verifyNoInteractions(service);
    }

    @Test
    void integrationFailuresDoNotReturnStorageOrAnalysisDetails() throws Exception {
        PoetService poets = mock(PoetService.class);
        PoemAnalysisService analyses = mock(PoemAnalysisService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new PoetController(poets), new PoemAnalysisAdminController(analyses))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var file = new MockMultipartFile("file", "portrait.png", "image/png", new byte[] {1, 2});
        when(poets.updateAvatar(eq(1L), any(), eq("avatar"), eq("replace")))
                .thenThrow(new java.io.IOException("private-storage-diagnostic"));
        when(analyses.startBatch(null, null, true)).thenThrow(new RuntimeException("private-model-diagnostic"));
        var avatar = mvc.perform(multipart("/api/admin/poets/1/avatar").file(file)).andReturn().getResponse();
        var batch = mvc.perform(post("/api/admin/poems/analysis/batch")).andReturn().getResponse();
        for (var response : java.util.List.of(avatar, batch)) {
            assertEquals(500, response.getStatus());
            assertFalse(response.getContentAsString().contains("private-"));
        }
    }

    private void assertBadRequest(ResponseEntity<Result<Map<String, String>>> response, String message) {
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(400, response.getBody().getCode());
        assertEquals(message, response.getBody().getMessage());
    }
}
