package com.sjg.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sjg.entity.LearningTask;
import com.sjg.exception.ContentConflictException;
import com.sjg.mapper.LearningTaskMapper;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;

/** 研学引用保存在 JSON 中，数据库外键无法保护它们。删除事务内按主键分批核对，包括草稿和已下架任务。 */
@Service
public class LearningMaterialGuard {
    private static final Set<String> TYPES = Set.of("poet", "poem", "scenic_spot", "event", "cultural_item");
    private static final int BATCH_SIZE = 100;
    private final LearningTaskMapper tasks;
    private final ObjectMapper json;

    public LearningMaterialGuard(LearningTaskMapper tasks, ObjectMapper json) {
        this.tasks = tasks;
        this.json = json;
    }

    public void requireUnreferenced(String type, Collection<Long> ids) {
        if (!TYPES.contains(type) || ids.isEmpty()) return;
        Set<Long> targets = Set.copyOf(ids);
        long cursor = 0;
        while (true) {
            var batch = tasks.selectList(new LambdaQueryWrapper<LearningTask>()
                    .select(LearningTask::getId, LearningTask::getTitle, LearningTask::getContentJson)
                    .gt(LearningTask::getId, cursor).orderByAsc(LearningTask::getId)
                    .last("LIMIT " + BATCH_SIZE + " FOR SHARE"));
            for (LearningTask task : batch) {
                checkTask(task, type, targets);
                cursor = task.getId();
            }
            if (batch.size() < BATCH_SIZE) return;
        }
    }

    private void checkTask(LearningTask task, String type, Set<Long> ids) {
        String label = "学习任务「" + task.getTitle() + "」(#" + task.getId() + ")";
        try {
            JsonNode root = json.readTree(task.getContentJson());
            if (root == null || !root.isObject()) throw new IllegalArgumentException();
            for (JsonNode resource : entries(root, "resources")) {
                if (matches(type, ids, resource.get("entityType"), resource.get("entityId"))) {
                    throw inUse(label);
                }
            }
            for (JsonNode step : entries(root, "steps")) {
                for (JsonNode question : entries(step, "questions")) {
                    for (JsonNode ref : entries(question, "entityRefs")) {
                        if (matches(type, ids, ref.get("type"), ref.get("id"))) throw inUse(label);
                    }
                    for (JsonNode id : entries(question, "entityIds")) {
                        if (matches(type, ids, question.get("entityType"), id)) throw inUse(label);
                    }
                }
            }
        } catch (JacksonException | IllegalArgumentException e) {
            throw new ContentConflictException(label + "的引用无法核对，请先修正任务内容再删除");
        }
    }

    private static Iterable<JsonNode> entries(JsonNode parent, String key) {
        if (parent == null || !parent.isObject()) throw new IllegalArgumentException();
        JsonNode entries = parent.get(key);
        if (entries == null || entries.isNull()) return java.util.List.of();
        if (!entries.isArray()) throw new IllegalArgumentException();
        return entries;
    }

    private static boolean matches(String type, Set<Long> ids, JsonNode rawType, JsonNode id) {
        if (rawType == null || !rawType.isString() || id == null || !id.isIntegralNumber()
                || !id.canConvertToLong() || id.asLong() <= 0) throw new IllegalArgumentException();
        String value = rawType.asString().strip().toLowerCase(Locale.ROOT);
        if ("spot".equals(value)) value = "scenic_spot";
        if (!TYPES.contains(value)) throw new IllegalArgumentException();
        return type.equals(value) && ids.contains(id.asLong());
    }

    private static ContentConflictException inUse(String label) {
        return new ContentConflictException(label + "仍引用该内容或关联诗词，已取消删除。请先核对任务材料");
    }
}
