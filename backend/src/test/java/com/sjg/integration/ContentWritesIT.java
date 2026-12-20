package com.sjg.integration;

import com.sjg.mapper.UserMapper;
import com.sjg.service.ContentReviewService;
import com.sjg.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"jwt.secret=isolated-content-write-tests-signing-key", "llm.api-key=", "oss.access-key-id="})
class ContentWritesIT {
    @Container
    static final MySQLContainer database = new MySQLContainer("mysql:8.4")
            .withDatabaseName("sjg_writes")
            .withInitScripts("integration-schema.sql", "integration-relations.sql", "db/migration/V29__learning_tasks.sql");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", database::getJdbcUrl);
        properties.add("spring.datasource.username", database::getUsername);
        properties.add("spring.datasource.password", database::getPassword);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired UserMapper users;
    @Autowired com.sjg.service.UserService accounts;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper json;
    @Autowired ContentReviewService reviews;
    @Autowired PlatformTransactionManager transactions;
    @Value("${local.server.port}") int port;
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;

    @BeforeEach
    void resetIsolatedDatabase() {
        for (String table : new String[]{"content_source_link", "source_document", "content_review", "cultural_item",
                "poem_event", "poet_relation", "poem_analysis",
                "poem", "poet", "event", "scenic_spot", "learning_task", "user"}) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("INSERT INTO user(id,username,password,role,status) VALUES (1,'it-editor','unused','admin','approved')");
        jdbc.update("INSERT IGNORE INTO source_document(id,source_type,title) VALUES(7,'book','共同书目')");
        token = jwt.generateToken(users.selectById(1L));
    }

    private HttpResponse<String> request(String method, String path, Object payload) throws Exception {
        var body = payload == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload));
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/" + path))
                .header("Content-Type", "application/json").method(method, body);
        if (path.startsWith("admin/")) builder.header("Authorization", "Bearer " + token);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void write(String method, String path, Object body, int expected) throws Exception {
        var response = request(method, "admin/" + path, body);
        assertEquals(expected, response.statusCode(), response.body());
        assertEquals(expected, json.readTree(response.body()).path("code").asInt(), response.body());
    }

    private HttpResponse<String> importFile(String route, String name, byte[] data) throws Exception {
        var header = "--test-sheet\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + name + "\"\r\nContent-Type: application/octet-stream\r\n\r\n";
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/admin/" + route + "/import"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=test-sheet")
                .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(header),
                        HttpRequest.BodyPublishers.ofByteArray(data),
                        HttpRequest.BodyPublishers.ofString("\r\n--test-sheet--\r\n"))).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private byte[] workbook(boolean legacy, int invalidColumn) throws Exception {
        try (org.apache.poi.ss.usermodel.Workbook book = legacy
                ? new org.apache.poi.hssf.usermodel.HSSFWorkbook() : new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            var sheet = book.createSheet("测试");
            sheet.createRow(0).createCell(0).setCellValue("名称");
            sheet.createRow(1).createCell(0).setCellValue("合成甲");
            var row = sheet.createRow(2);
            row.createCell(0).setCellValue("合成乙");
            if (invalidColumn > 0) row.createCell(invalidColumn).setCellValue("无效数字");
            var buffer = new java.io.ByteArrayOutputStream();
            book.write(buffer);
            return buffer.toByteArray();
        }
    }

    @ParameterizedTest
    @CsvSource({"poems,poem,2", "poets,poet,1", "events,event,2", "spots,scenic_spot,3"})
    void spreadsheetImportRejectsBadRowsBeforeWritingAndSupportsBothFormats(
            String route, String table, int invalidColumn) throws Exception {
        var rejected = importFile(route, "invalid.xlsx", workbook(false, invalidColumn));
        assertEquals(400, rejected.statusCode(), rejected.body());
        assertTrue(rejected.body().contains("第 3 行"), rejected.body());
        assertFalse(rejected.body().contains("无效数字"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM content_review", Integer.class));
        for (boolean legacy : new boolean[]{true, false}) {
            var response = importFile(route, legacy ? "sample.xls" : "sample.xlsx", workbook(legacy, 0));
            assertEquals(200, response.statusCode(), response.body());
            assertTrue(response.body().contains("成功导入 2"));
        }
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        assertEquals(4, jdbc.queryForObject(
                "SELECT COUNT(*) FROM content_review WHERE entity_type=? AND status='needs_review'", Integer.class, table));
    }

    @Test
    void failedSpreadsheetImportRollsBackAndDoesNotExposeDatabaseDetails() throws Exception {
        var invalid = importFile("poets", "invalid.xls", new byte[]{1, 2, 3});
        assertEquals(400, invalid.statusCode());
        assertTrue(invalid.body().contains("Excel"));
        forceReviewFailure();
        try {
            var response = importFile("poets", "test.xlsx", workbook(false, 0));
            assertTrue(response.statusCode() >= 400);
            assertFalse(response.body().contains("ck_test_failure"));
            assertFalse(response.body().contains("INSERT INTO"));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM poet", Integer.class));
        } finally {
            jdbc.execute("ALTER TABLE content_review DROP CHECK ck_test_failure");
        }
    }

    @Test
    void taskEditsCannotRotateTheShareCodeOrRewriteOwnership() throws Exception {
        jdbc.update("INSERT INTO learning_task(id,task_code,title,content_json,created_by,export_template) VALUES " +
                "(41,'stable-code','原任务','{}',1,'custom')");
        write("PUT", "learning-tasks/41", Map.of("title", "更新任务", "contentJson", "{}", "createdBy", 88), 200);
        var updated = jdbc.queryForMap("SELECT * FROM learning_task WHERE id=41");
        assertEquals("stable-code", updated.get("task_code"));
        assertEquals(1L, updated.get("created_by"));
        assertEquals("custom", updated.get("export_template"));
        write("PUT", "learning-tasks/41", Map.of("title", "错任务", "contentJson", "{}", "taskCode", "other"), 409);
        assertEquals(updated, jdbc.queryForMap("SELECT * FROM learning_task WHERE id=41"));
    }

    private void publishedReview(String type) {
        jdbc.update("INSERT INTO content_review(entity_type,entity_id,status,reviewer_id,reviewed_at,review_note) " +
                "VALUES (?,41,'published',1,NOW(),'原审核')", type);
    }

    private Map<String, Object> review(String type) {
        return jdbc.queryForMap("SELECT * FROM content_review WHERE entity_type=? AND entity_id=41", type);
    }

    private void assertPending(String type) {
        var row = review(type);
        assertEquals("needs_review", row.get("status"));
        assertNull(row.get("reviewer_id"));
        assertNull(row.get("reviewed_at"));
        assertEquals("实体内容更新，需重新审核", row.get("review_note"));
    }

    private void publishedCulture(String category) {
        jdbc.update("INSERT INTO cultural_item(id,category,title,content,status,image_anime_url) " +
                "VALUES (41,?,'原题','已有正文','published','旧插图')", category);
        publishedReview("cultural_item");
    }

    private Map<String, Object> detail(String category) {
        return jdbc.queryForMap("SELECT * FROM " + category + "_detail WHERE item_id=41");
    }

    @ParameterizedTest
    @CsvSource({
            "festival,festivalDetail,origin,origin,customs,customs",
            "craft,craftDetail,materials,materials,tools,tools",
            "literature,literatureDetail,genre,genre,plotSummary,plot_summary",
            "food_opera,foodOperaDetail,ingredients,ingredients,historicalOrigin,historical_origin"
    })
    void legacyTitleAndPartialUpdatesPreserveUnspecifiedColumns(
            String category, String key, String first, String firstColumn, String second, String secondColumn)
            throws Exception {
        publishedCulture(category);
        jdbc.update("INSERT INTO " + category + "_detail(item_id," + firstColumn + "," + secondColumn +
                ") VALUES (41,'原值','受保护')");
        if ("craft".equals(category)) jdbc.update("UPDATE craft_detail SET difficulty_level=4 WHERE item_id=41");
        var before = detail(category);
        jdbc.update("INSERT INTO content_source_link(entity_type,entity_id,source_document_id,locator) VALUES " +
                "('cultural_item',41,7,'页14')");
        var source = jdbc.queryForMap("SELECT * FROM content_source_link");
        var item = Map.of("category", category, "title", "新题", "id", 41);
        write("PUT", "cultural/41", Map.of("item", item), 200);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM " + category + "_detail", Integer.class));
        assertEquals(before, detail(category));
        assertEquals("新题", jdbc.queryForObject("SELECT title FROM cultural_item WHERE id=41", String.class));
        assertEquals("旧插图", jdbc.queryForObject("SELECT image_anime_url FROM cultural_item WHERE id=41", String.class));
        assertEquals("draft", jdbc.queryForObject("SELECT status FROM cultural_item WHERE id=41", String.class));
        assertPending("cultural_item");
        assertEquals(404, request("GET", "public/cultural/41", null).statusCode());

        write("PUT", "cultural/41", Map.of("item", item, key, Map.of()), 200);
        var withNull = new HashMap<String, Object>();
        withNull.put("item", item);
        withNull.put(key, null);
        write("PUT", "cultural/41", withNull, 200);
        assertEquals(before, detail(category));
        write("PUT", "cultural/41", Map.of("item", item, key, Map.of(first, "更正", second, "  ")), 200);
        before.put(firstColumn, "更正");
        assertEquals(before, detail(category));
        assertEquals(source, jdbc.queryForMap("SELECT * FROM content_source_link"));
        var display = request("GET", "admin/cultural/41", null);
        assertEquals(200, display.statusCode(), display.body());
        assertEquals("更正", json.readTree(display.body()).path("data").path("detail").path(first).asText());
    }

    @ParameterizedTest
    @CsvSource({"festival,festivalDetail,food,food", "craft,craftDetail,materials,materials",
            "literature,literatureDetail,originRegion,origin_region", "food_opera,foodOperaDetail,subCategory,sub_category"})
    void createCannotSelfPublishAndDetailMayBeAddedLater(
            String category, String key, String field, String column) throws Exception {
        var item = Map.of("category", category, "title", "新条目", "source", "manual", "status", "published");
        write("POST", "cultural", Map.of("item", item, key, Map.of()), 200);
        long id = jdbc.queryForObject("SELECT id FROM cultural_item WHERE title='新条目'", Long.class);
        assertEquals("draft", jdbc.queryForObject("SELECT status FROM cultural_item WHERE id=?", String.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + category + "_detail", Integer.class));
        write("PUT", "cultural/" + id, Map.of("item", item, key, Map.of(field, "新详情")), 200);
        assertEquals("新详情", jdbc.queryForObject(
                "SELECT " + column + " FROM " + category + "_detail WHERE item_id=?", String.class, id));
    }
    @ParameterizedTest
    @CsvSource({"poems,poem,title", "poets,poet,name", "events,event,title", "spots,scenic_spot,name"})
    void requestsCannotRedirectEditsOrReuseIds(String path, String table, String field) throws Exception {
        jdbc.update("INSERT INTO " + table + "(id," + field + ") VALUES (41,'原值')");
        publishedReview(table);
        write("PUT", path + "/41", Map.of("id", 42, field, "改错了"), 400);
        write("POST", path, Map.of("id", 42, field, "指定主键"), 400);
        write("PUT", path + "/42", Map.of(field, "改错了"), 404);
        assertEquals("原值", jdbc.queryForObject("SELECT " + field + " FROM " + table, String.class));
        assertEquals("published", review(table).get("status"));
    }

    @Test
    void taskDeletionNeverDiscardsStudentWorkOrBreaksAnActiveShare() throws Exception {
        jdbc.update("INSERT INTO learning_task(id,task_code,title,content_json,status) VALUES " +
                "(41,'archived','有成果','{}','archived'),(42,'live','已发布','{}','published')," +
                "(43,'unused','未使用','{}','draft')");
        jdbc.update("INSERT INTO learning_submission(task_id,session_key_hash,answers_json,status) VALUES " +
                "(41,'reader1','{}','draft'),(41,'reader2','{}','submitted')");
        write("DELETE", "learning-tasks/41", null, 409);
        write("DELETE", "learning-tasks/42", null, 409);
        write("DELETE", "learning-tasks/43", null, 200);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM learning_submission", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM learning_task WHERE id IN (41,42)", Integer.class));
        write("DELETE", "learning-tasks/43", null, 404);
    }

    @Test
    void unchangedCulturalFormDoesNotWithdrawPublishedContentButDetailEditsDo() throws Exception {
        publishedCulture("festival");
        jdbc.update("INSERT INTO festival_detail(item_id,customs,food) VALUES (41,'赛龙舟','粽子')");
        var before = review("cultural_item");
        var item = Map.of("id", 41, "category", "festival", "title", "原题");
        write("PUT", "cultural/41", Map.of("item", item, "festivalDetail", Map.of("customs", "赛龙舟", "food", "")), 200);
        assertEquals(before, review("cultural_item"));
        assertEquals(200, request("GET", "public/cultural/41", null).statusCode());
        write("PUT", "cultural/41", Map.of("item", item, "festivalDetail", Map.of("customs", "观龙舟")), 200);
        assertPending("cultural_item");
        assertEquals("draft", jdbc.queryForObject("SELECT status FROM cultural_item", String.class));
        assertEquals("观龙舟", detail("festival").get("customs"));
        assertEquals("粽子", detail("festival").get("food"));
        assertEquals(404, request("GET", "public/cultural/41", null).statusCode());
    }

    @Test
    void twoEditorsAddingDifferentCraftFieldsKeepBothChanges() throws Exception {
        publishedCulture("craft");
        var base = Map.of("category", "craft", "id", 41);
        var jobs = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var start = new java.util.concurrent.CyclicBarrier(2);
            var a = jobs.submit(() -> {
                start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                return request("PUT", "admin/cultural/41", Map.of("item", base, "craftDetail", Map.of("tools", "刻刀")));
            });
            var b = jobs.submit(() -> {
                start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                return request("PUT", "admin/cultural/41", Map.of("item", base, "craftDetail", Map.of("materials", "梨木")));
            });
            assertEquals(200, a.get(15, java.util.concurrent.TimeUnit.SECONDS).statusCode());
            assertEquals(200, b.get(15, java.util.concurrent.TimeUnit.SECONDS).statusCode());
        } finally {
            jobs.shutdownNow();
        }
        assertEquals("梨木", detail("craft").get("materials"));
        assertEquals("刻刀", detail("craft").get("tools"));
        assertPending("cultural_item");
    }

    @Test
    void inconsistentPayloadsNeverChangeAnyRow() throws Exception {
        publishedCulture("craft");
        jdbc.update("INSERT INTO craft_detail(item_id,tools) VALUES (41,'刻刀')");
        var original = jdbc.queryForMap("SELECT * FROM cultural_item WHERE id=41");
        var metadata = review("cultural_item");
        var item = Map.of("category", "craft", "title", "错写");
        write("PUT", "cultural/41", Map.of("item", Map.of("title", "缺类别")), 400);
        write("PUT", "cultural/41", Map.of("item", Map.of("category", "invalid")), 400);
        write("PUT", "cultural/41", Map.of("item", Map.of("category", "festival")), 409);
        write("PUT", "cultural/41", Map.of("item", Map.of("id", 42, "category", "craft")), 400);
        write("PUT", "cultural/41", Map.of("item", item, "craftDetail", Map.of("itemId", 42)), 400);
        write("PUT", "cultural/41", Map.of("item", item, "festivalDetail", Map.of("food", "错类")), 400);
        write("PUT", "cultural/41", Map.of("item", item, "craftDetail", Map.of("tools", "错写"),
                "literatureDetail", Map.of()), 400);
        write("POST", "cultural", Map.of("item", Map.of("id", 42, "category", "craft", "title", "自选ID")), 400);
        write("POST", "cultural", Map.of("item", item, "craftDetail", Map.of("itemId", 41)), 400);
        write("PUT", "cultural/42", Map.of("item", item), 404);
        assertEquals(original, jdbc.queryForMap("SELECT * FROM cultural_item"));
        assertEquals(metadata, review("cultural_item"));
        assertEquals("刻刀", detail("craft").get("tools"));
    }

    private void forceReviewFailure() {
        jdbc.execute("ALTER TABLE content_review ADD CONSTRAINT ck_test_failure CHECK (status <> 'needs_review')");
    }

    private void assertFailedWrite(String method, String path, Object body) throws Exception {
        try {
            var response = request(method, "admin/" + path, body);
            assertTrue(response.statusCode() == 400 || response.statusCode() == 500, response.body());
            assertFalse(response.body().contains("ck_test_failure"));
        } finally {
            jdbc.execute("ALTER TABLE content_review DROP CHECK ck_test_failure");
        }
    }

    @ParameterizedTest
    @CsvSource({"poems,poem,title", "poets,poet,name", "events,event,title", "spots,scenic_spot,name"})
    void failureToCreateReviewRollsBackNewEntity(String path, String table, String field) throws Exception {
        forceReviewFailure();
        assertFailedWrite("POST", path, Map.of(field, "新内容"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM content_review", Integer.class));
        write("POST", path, Map.of(field, "新内容"), 200);
        assertEquals("needs_review", jdbc.queryForObject(
                "SELECT status FROM content_review WHERE entity_type=? AND entity_id=(SELECT id FROM " + table + ")",
                String.class, table));
    }

    @ParameterizedTest
    @CsvSource({"poems,poem,title", "poets,poet,name", "events,event,title", "spots,scenic_spot,name"})
    void failedReReviewKeepsPublishedOriginal(String path, String table, String field) throws Exception {
        jdbc.update("INSERT INTO " + table + "(id," + field + ") VALUES (41,'原值')");
        publishedReview(table);
        var before = review(table);
        forceReviewFailure();
        assertFailedWrite("PUT", path + "/41", Map.of(field, "不应写入"));
        assertEquals("原值", jdbc.queryForObject("SELECT " + field + " FROM " + table + " WHERE id=41", String.class));
        assertEquals(before, review(table));
        write("PUT", path + "/41", Map.of(field, "编辑成功"), 200);
        assertPending(table);
        assertEquals("编辑成功", jdbc.queryForObject("SELECT " + field + " FROM " + table + " WHERE id=41", String.class));
    }

    @Test
    void failedReReviewKeepsTitleDetailsAndPublicVisibility() throws Exception {
        publishedCulture("craft");
        jdbc.update("INSERT INTO craft_detail(item_id,tools) VALUES (41,'刻刀')");
        var before = review("cultural_item");
        forceReviewFailure();
        assertFailedWrite("PUT", "cultural/41", Map.of("item", Map.of("category", "craft", "title", "新题"),
                "craftDetail", Map.of("tools", "新工具")));
        assertEquals("原题", jdbc.queryForObject("SELECT title FROM cultural_item WHERE id=41", String.class));
        assertEquals("刻刀", detail("craft").get("tools"));
        assertEquals(before, review("cultural_item"));
        assertEquals(200, request("GET", "public/cultural/41", null).statusCode());
    }

    @Test
    void failedDetailChangeDoesNotDemoteOriginal() throws Exception {
        publishedCulture("literature");
        var before = review("cultural_item");
        var response = request("PUT", "admin/cultural/41", Map.of("item", Map.of("category", "literature", "title", "改题"),
                "literatureDetail", Map.of("relatedScenicSpots", "invalid-json")));
        assertTrue(response.statusCode() >= 400);
        assertEquals("原题", jdbc.queryForObject("SELECT title FROM cultural_item WHERE id=41", String.class));
        assertEquals(before, review("cultural_item"));
        assertEquals(200, request("GET", "public/cultural/41", null).statusCode());
    }

    @Test
    void withdrawalAndReviewAreAtomicAndLegacyPublishCannotSkipReview() throws Exception {
        publishedCulture("craft");
        var before = review("cultural_item");
        forceReviewFailure();
        assertFailedWrite("PUT", "cultural/41/status", Map.of("status", "draft"));
        assertEquals("published", jdbc.queryForObject("SELECT status FROM cultural_item WHERE id=41", String.class));
        assertEquals(before, review("cultural_item"));
        write("PUT", "cultural/41/status", Map.of("status", "draft"), 200);
        assertPending("cultural_item");
        reviews.transition("cultural_item", 41L, "approved", 1L, null);
        assertNull(review("cultural_item").get("review_note"));
        write("PUT", "cultural/41/status", Map.of("status", "published"), 409);
        assertEquals("draft", jdbc.queryForObject("SELECT status FROM cultural_item WHERE id=41", String.class));
        assertEquals("approved", review("cultural_item").get("status"));
    }

    @ParameterizedTest
    @CsvSource({"poems,poem", "poets,poet", "events,event", "spots,scenic_spot", "cultural,cultural_item"})
    void missingDeleteTargetCannotPurgeOtherRecords(String route, String type) throws Exception {
        publishedReview(type);
        var before = review(type);
        write("DELETE", route + "/41", null, 404);
        assertEquals(before, review(type));
    }

    @Test
    void sourceAndTaskEditsRejectMismatchedIdentities() throws Exception {
        jdbc.update("INSERT INTO learning_task(id,task_code,title,content_json) VALUES (41,'lesson','原任务','{}')");
        write("PUT", "learning-tasks/41", Map.of("id", 42, "title", "另一任务", "taskCode", "other",
                "contentJson", "{}"), 400);
        write("PUT", "source-documents/7", Map.of("id", 8, "sourceType", "book", "title", "错书"), 400);
        write("POST", "source-documents", Map.of("id", 8, "sourceType", "book", "title", "指定主键"), 400);
        assertEquals("原任务", jdbc.queryForObject("SELECT title FROM learning_task WHERE id=41", String.class));
        assertEquals("共同书目", jdbc.queryForObject("SELECT title FROM source_document", String.class));
    }

    @Test
    void clearingOptionalPublicFieldsDoesNotEraseUnsubmittedMediaOrEmptyDetailFields() throws Exception {
        publishedCulture("craft");
        String urls = json.writeValueAsString(java.util.List.of("/images/a.webp", "/images/b.jpg"));
        jdbc.update("UPDATE cultural_item SET summary='旧简介', image_url=?,region='济南' WHERE id=41", urls);
        jdbc.update("INSERT INTO craft_detail(item_id,tools,difficulty_level) VALUES (41,'刻刀',4)");
        var patch = Map.of("item", Map.of("category", "craft", "summary", "", "region", ""),
                "craftDetail", Map.of("tools", " ", "difficultyLevel", 0));
        write("PUT", "cultural/41", patch, 200);
        write("PUT", "cultural/41", patch, 200);
        var item = jdbc.queryForMap("SELECT * FROM cultural_item WHERE id=41");
        assertEquals("", item.get("summary"));
        assertEquals("", item.get("region"));
        assertEquals(urls, item.get("image_url"));
        assertEquals("已有正文", item.get("content"));
        var craft = detail("craft");
        assertEquals("刻刀", craft.get("tools"));
        assertEquals(0, craft.get("difficulty_level"));
        assertPending("cultural_item");
    }

    @Test
    void editCreatesAMissingReviewAndDemotesAnApprovedRecord() throws Exception {
        jdbc.update("INSERT INTO poem(id,title) VALUES(41,'缺审核的诗')");
        write("PUT", "poems/41", Map.of("title", "第一稿"), 200);
        assertEquals("needs_review", review("poem").get("status"));
        reviews.transition("poem", 41L, "approved", 1L, "上次审查");
        write("PUT", "poems/41", Map.of("title", "第二稿"), 200);
        assertPending("poem");
    }

    @Test
    void adminCannotDisableItselfOrReplayObsoleteAccountActions() throws Exception {
        jdbc.update("INSERT INTO user(id,username,password,status) VALUES(2,'reader','test-secret','pending')");
        write("PUT", "users/1/disable", null, 409);
        write("PUT", "users/1/reject", null, 409);
        write("PUT", "users/2/enable", null, 409);
        write("PUT", "users/2/approve", null, 200);
        write("PUT", "users/2/approve", null, 409);
        write("PUT", "users/2/reject", null, 409);
        write("PUT", "users/2/disable", null, 200);
        write("PUT", "users/2/approve", null, 409);
        write("PUT", "users/2/enable", null, 200);
        assertEquals(3, jdbc.queryForObject("SELECT credential_version FROM user WHERE id=2", Integer.class));
        var response = request("GET", "admin/users", null);
        assertEquals(200, response.statusCode());
        assertFalse(response.body().contains("test-secret"));
        assertFalse(response.body().contains("credentialVersion"));
    }

    @ParameterizedTest
    @CsvSource({"poet,poets,poet,name", "poem,poems,poem,title", "event,events,event,title",
            "spot,spots,scenic_spot,name", "cultural_item,cultural,cultural_item,title"})
    void referencedLearningMaterialsCannotBeDeleted(String type, String route, String table, String field) throws Exception {
        jdbc.update("INSERT INTO " + table + "(id," + field + ") VALUES (41,'学习材料')");
        publishedReview(table);
        var content = Map.of("resources", java.util.List.of(Map.of("entityType", type, "entityId", 41)));
        jdbc.update("INSERT INTO learning_task(task_code,title,content_json,status) VALUES ('lesson','研学',?,'published')",
                json.writeValueAsString(content));
        write("DELETE", route + "/41", null, 409);
        assertEquals("published", review(table).get("status"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id=41", Integer.class));
    }

    @Test
    void deletingAnAuthorCannotOrphanAPoemQuestionEvenForArchivedTasks() throws Exception {
        jdbc.update("INSERT INTO poet(id,name) VALUES(41,'诗人')");
        jdbc.update("INSERT INTO poem(id,title,poet_id) VALUES(32,'课堂诗词',41)");
        publishedReview("poet");
        jdbc.update("INSERT INTO learning_task(task_code,title,content_json,status) VALUES ('old','历史课','{}','archived')");
        for (var question : java.util.List.of(Map.of("entityType", "poem", "entityIds", java.util.List.of(32)),
                Map.of("entityRefs", java.util.List.of(Map.of("type", "poem", "id", 32))))) {
            var content = Map.of("steps", java.util.List.of(Map.of("questions", java.util.List.of(question))));
            jdbc.update("UPDATE learning_task SET content_json=?", json.writeValueAsString(content));
            write("DELETE", "poets/41", null, 409);
        }
        jdbc.update("UPDATE learning_task SET content_json='invalid'");
        write("DELETE", "poets/41", null, 409);
        assertEquals("published", review("poet").get("status"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM poem WHERE id=32", Integer.class));
    }

    @Test
    void concurrentAdminDisablesLeaveOneActiveAdministrator() throws Exception {
        jdbc.update("INSERT INTO user(id,username,password,role,status) VALUES (2,'other-editor','unused','admin','approved')");
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CyclicBarrier(2);
        try {
            // 两位管理员均已通过身份验证，在进入同一业务方法前同时放行。
            var first = pool.submit(() -> disableAtBarrier(start, 2L, "it-editor"));
            var second = pool.submit(() -> disableAtBarrier(start, 1L, "other-editor"));
            var results = java.util.List.of(first.get(15, java.util.concurrent.TimeUnit.SECONDS),
                    second.get(15, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM user WHERE status='approved' AND role='admin'", Integer.class));
            assertEquals(1, results.stream().filter(Boolean::booleanValue).count());
            assertEquals(1, jdbc.queryForObject("SELECT SUM(credential_version) FROM user", Integer.class));
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean disableAtBarrier(java.util.concurrent.CyclicBarrier start, Long target, String actor) throws Exception {
        start.await(10, java.util.concurrent.TimeUnit.SECONDS);
        try {
            accounts.disable(target, actor);
            return true;
        } catch (com.sjg.exception.ContentConflictException e) {
            return false;
        }
    }

    @Test
    void earlierSnapshotCannotRepublishAfterAnEdit() {
        jdbc.update("INSERT INTO poem(id,title) VALUES(41,'原诗')");
        publishedReview("poem");
        jdbc.update("UPDATE content_review SET status='approved'");
        jdbc.update("INSERT INTO content_source_link(entity_type,entity_id,source_document_id) VALUES ('poem',41,7)");
        var other = new TransactionTemplate(transactions);
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var delayed = new TransactionTemplate(transactions);
        delayed.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        delayed.executeWithoutResult(tx -> {
            assertEquals("approved", review("poem").get("status"));
            other.executeWithoutResult(editor -> {
                jdbc.update("UPDATE poem SET title='新内容' WHERE id=41");
                jdbc.update("UPDATE content_review SET status='needs_review' WHERE entity_type='poem'");
            });
            assertThrows(IllegalStateException.class, () -> reviews.transition("poem", 41L, "published", 1L, null));
            tx.setRollbackOnly();
        });
        assertEquals("needs_review", review("poem").get("status"));
    }

    @Test
    void repeatedLinkWithoutLocatorIsRejectedAndDoesNotDuplicateEvidence() {
        jdbc.update("INSERT INTO poem(id,title) VALUES(41,'诗')");
        for (String locator : new String[]{null, "", "   "}) {
            var link = new com.sjg.entity.ContentSourceLink();
            link.setEntityType("poem");
            link.setEntityId(41L);
            link.setSourceDocumentId(7L);
            link.setLocator(locator);
            if (locator == null) reviews.linkSource(link);
            else assertThrows(IllegalArgumentException.class, () -> reviews.linkSource(link));
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM content_source_link", Integer.class));
    }

    @Test
    void poetCascadeCleansBothSidesAndPreservesOtherContentAndSharedSources() throws Exception {
        jdbc.update("INSERT INTO poet(id,name) VALUES (40,'甲'),(41,'乙'),(42,'丙')");
        jdbc.update("INSERT INTO poet_relation(id,poet_a_id,poet_b_id,relation_type) VALUES " +
                "(21,40,41,'交游'),(22,41,42,'交游'),(23,40,42,'交游')");
        jdbc.update("INSERT INTO poem(id,title,poet_id) VALUES(31,'甲诗',40),(32,'乙诗',41)");
        jdbc.update("INSERT INTO poem_analysis(id,poem_id) VALUES (51,31),(52,32)");
        jdbc.update("INSERT INTO event(id,title) VALUES(8,'同一次聚会')");
        jdbc.update("INSERT INTO poem_event(poem_id,event_id) VALUES (31,8),(32,8)");
        jdbc.update("INSERT INTO content_review(entity_type,entity_id,status) VALUES " +
                "('poet',41,'published'),('poem',32,'published'),('poem_analysis',52,'published')," +
                "('poet_relation',21,'published'),('poet_relation',22,'published'),('poet_relation',23,'published')");
        jdbc.update("INSERT INTO content_source_link(entity_type,entity_id,source_document_id) " +
                "SELECT entity_type,entity_id,7 FROM content_review");
        write("DELETE", "poets/41", null, 200);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM poet", Integer.class));
        assertEquals(31, jdbc.queryForObject("SELECT id FROM poem", Integer.class));
        assertEquals(31, jdbc.queryForObject("SELECT poem_id FROM poem_event", Integer.class));
        assertEquals(51, jdbc.queryForObject("SELECT id FROM poem_analysis", Integer.class));
        assertEquals(23, jdbc.queryForObject("SELECT id FROM poet_relation", Integer.class));
        assertEquals(23, jdbc.queryForObject("SELECT entity_id FROM content_review", Integer.class));
        assertEquals(23, jdbc.queryForObject("SELECT entity_id FROM content_source_link", Integer.class));
        assertEquals(7, jdbc.queryForObject("SELECT id FROM source_document", Integer.class));
        assertEquals(8, jdbc.queryForObject("SELECT id FROM event", Integer.class));
    }

    @Test
    void editingAlreadyPendingRowRemovesStaleReviewerAndNote() throws Exception {
        jdbc.update("INSERT INTO poem(id,title) VALUES(41,'原诗')");
        publishedReview("poem");
        jdbc.update("UPDATE content_review SET status='needs_review'");
        write("PUT", "poems/41", Map.of("title", "第二稿"), 200);
        assertPending("poem");
        reviews.transition("poem", 41L, "approved", 1L, "  ");
        assertNull(review("poem").get("review_note"));
    }
}
