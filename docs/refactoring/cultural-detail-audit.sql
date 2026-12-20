-- MySQL 8 只读汇总。先确认目标为同一业务库的只读副本。
-- 缺详情可能是录入时只填了公共字段。该结果不能证明曾被误删，不能作为回填依据。
WITH categories AS (
    SELECT 'festival' AS category
    UNION ALL SELECT 'craft'
    UNION ALL SELECT 'literature'
    UNION ALL SELECT 'food_opera'
), details AS (
    SELECT item_id, 'festival' AS category FROM festival_detail
    UNION ALL SELECT item_id, 'craft' FROM craft_detail
    UNION ALL SELECT item_id, 'literature' FROM literature_detail
    UNION ALL SELECT item_id, 'food_opera' FROM food_opera_detail
), totals AS (
    SELECT c.category, COUNT(*) AS total,
           SUM(d.item_id IS NULL) AS missing_detail
    FROM cultural_item c
    LEFT JOIN details d ON d.item_id = c.id AND d.category = c.category
    GROUP BY c.category
), inconsistent AS (
    SELECT d.category,
           SUM(c.id IS NULL) AS orphan_detail,
           SUM(c.id IS NOT NULL AND NOT (c.category <=> d.category)) AS wrong_category
    FROM details d
    LEFT JOIN cultural_item c ON c.id = d.item_id
    GROUP BY d.category
)
SELECT k.category, COALESCE(t.total, 0) AS total,
       COALESCE(t.missing_detail, 0) AS missing_detail,
       COALESCE(i.orphan_detail, 0) AS orphan_detail,
       COALESCE(i.wrong_category, 0) AS wrong_category
FROM categories k
LEFT JOIN totals t ON t.category = k.category
LEFT JOIN inconsistent i ON i.category = k.category
ORDER BY k.category;
