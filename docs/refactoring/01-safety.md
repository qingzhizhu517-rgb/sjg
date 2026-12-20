# 01　文化数据保护与事务计划

**目标**　旧客户端只改标题也能保住四类详情，正文与送审状态始终一致。

**方案**　将最小修复限制在旧请求解释、更新语义和测试。把候选整改、通用事务与历史缺口核查拆为独立工作包。

**技术栈**　Java 17、MyBatis-Plus、MySQL 8.4、JUnit 5、Mockito、Testcontainers

---

[目录与进度](README.md) · [重构总计划](00-plan.md) · [工作包与依赖](08-worklist.md) · [接口台账](07-api-register.md)

## 从这里开始

**本章覆盖 S01、S02、S04、B01、B03。** S03 与 S05 的环境和发布步骤见[第六章](06-verification-release.md)。紧急修复采用现有表结构，单独出包。先在隔离环境验证，任何线上写入须另行进入发布流程。

### 文件与职责

|文件|已实现的约束|
|---|---|
|[CulturalItemService](../../backend/src/main/java/com/sjg/service/CulturalItemService.java)、[CulturalItemPatch](../../backend/src/main/java/com/sjg/service/CulturalItemPatch.java)|锁主记录，核对类别与 ID，白名单更新主表与扩展表。仅实际编辑触发重审|
|[ContentWrite](../../backend/src/main/java/com/sjg/service/ContentWrite.java)、[ContentGovernanceCleanupService](../../backend/src/main/java/com/sjg/service/ContentGovernanceCleanupService.java)|统一主键、标题、影响行数、治理更新与关联清理|
|[ContentReviewService](../../backend/src/main/java/com/sjg/service/ContentReviewService.java)|在同一事务中按实体、审核记录的顺序加锁，校验来源与发布流转|
|[LearningMaterialGuard](../../backend/src/main/java/com/sjg/service/LearningMaterialGuard.java)|删除前核对研学资源、问题引用及诗人名下的诗词|
|[SpreadsheetRow](../../backend/src/main/java/com/sjg/service/SpreadsheetRow.java)|四类表格读取、数字与必填列检查，防止把无效关联悄悄变成空值|
|[CulturalDetailPreservationTest](../../backend/src/test/java/com/sjg/service/CulturalDetailPreservationTest.java)、[ContentWritesIT](../../backend/src/test/java/com/sjg/integration/ContentWritesIT.java)|单元测试约束漏传不删除，真实 MySQL 验证事务、全字段、接口状态与并发|
|[只读汇总](cultural-detail-audit.sql)|只列四类详情数量和异常计数，无正文、账号或数据变更|

## S01　先让旧行为被测试抓到

上轮在隔离 MySQL 9.0.1 与实际浏览器中，只改标题，四次 HTTP 都为 200。下表是样本主键，不能带进生产脚本。现有规则会把编辑项送回 `needs_review`，这是预期结果。

|类别与样本|浏览器实际发送|旧版扩展行数|修复后预期|
|---|---|---|---|
|工艺 21|`item`|1 → 0|1 → 1，材料、工具、工序和其余列逐字保留|
|文学 22|`item`|1 → 0|1 → 1，人物、情节、采录出处保留|
|饮食戏曲 23|`item`|1 → 0|1 → 1，子类、原料、历史与现状保留|
|节庆 24|含 `festivalDetail`|1 → 1|有详情和省略详情两种请求均安全|

**复核结论。** 旧服务对四类缺失详情的请求都会进入删除路径。原表单实际发送的节庆详情使当时的节庆样本得以保留。修复后，使用基线管理端与新管理端分别修改四类条目，全部扩展行和字段均保持一致。见[实测记录](09-verification.md)。

新增测试优先覆盖遗漏详情、空对象、字段部分更新、错误类别、正文与详情 ID 冲突、同值保存、并发追加和事务失败。直接维护仓库里的测试，避免文档里的代码副本与实现漂移。

## S02　最小兼容改动

### 旧版写入语义

|输入|处理|失败时的准则|
|---|---|---|
|新建，合法类别，仅公共项|允许无扩展行，沿用人工草稿、AI 待审初值，治理记录进入待审|不得向别的类别插行，不信任客户端自带已发布状态|
|更新，省略任何详情或匹配的详情为 null|仅更新允许变更的公共项，详情不发写 SQL|省略和 null 在旧 DTO 无从区分，均不表示清空|
|匹配详情 `{}` 或空白默认值|空对象忽略，保留数据库已有值。旧表单自动填充的空字符串不能清掉已有正文|需要清空的编辑走 D05 明确意图，页面提示旧表单无法执行清空|
|匹配详情有值|仅改显式提供且有意义的字段。已有行定向更新，无行且确有内容才插入。数值 0 和布尔 false 需按类型处理|无任何无关扩展表 DML，不按对象默认值覆盖缺省列|
|类别缺失、未知、跨类别多段、类型不匹配、路径 ID 与正文 ID 或详情 itemId 冲突|参数不完整、错误组合回 400。试图把已存在条目改成另一类别回 409，单独迁类不在本批|主表、扩展、审核和来源均保持原值|
|ID 不存在、校验后被删除、影响行数异常|不存在回 404，状态冲突回 409，原子回滚。相同值更新先识别无变化，不能靠受影响行数推断存在性|不得创建孤立扩展或审核记录|
|确实删除实体|仍只允许专用删除命令触发级联，按 D02 预览并二次核实|任何失败回滚事务，删除中禁止误清公共书目或别的实体|

### 本批事务顺序

1. 锁定 URL 对应的 `cultural_item` 主键，读出真实类别和旧状态。按路径 ID 校验正文与每段详情，拒绝跨类别和错主键写入。
2. 仅比较白名单字段。公共字段中的简介和区域允许显式空字符串。正文与扩展字段不接受空白覆盖，数字 `0` 保留。缺省媒体、旧水墨图片与来源不变。
3. 主表有变化时只写变化列并转草稿。仅在提交了匹配的详情段时读取相应扩展表，有变化则更新，有内容且行不存在才插入。
4. 两边都没有实际变化时直接返回，不改审核与可见性。只改详情也转草稿。发生有效编辑时，同一事务调 `resetReviewForEdit`，把审核设为 `needs_review`。
5. 任何一步出错都回滚。原成功响应保持不变。旧表单仍然可能携带对同一字段的过期值，C02 再引入版本校验。
6. 新建与更新共享同一套详情权限。只有专用删除路径会清理四张详情表的记录。

在 `backend/` 下运行下列命令。第二条需要 Docker，会实际启动 MySQL 和嵌入式 Tomcat。

```bash
./mvnw -B -Dtest=CulturalDetailPreservationTest,CulturalItemServiceReviewTest,CulturalItemServiceContextTest test
./mvnw -B -Pintegration -Dit.test=ContentWritesIT,PlatformSecurityIT verify
```

|操作|四类共同断言|
|---|---|
|创建后读取|GET 的 `item + detail` 与请求一致，无其他类型的详情|
|只改名称|扩展行数量、主键和所有字段逐列一致，状态回待审|
|改一个扩展字段|只有指定列变化，省略字段原封不动|
|空值与主动清除|S02 误传空值不清除，D05 的显式清空只清选定字段并留下记录|
|错类别与冲突主键|请求被拒，四表、主表和审核记录无变化|

## S04　历史缺口只读检查

在已确认的同一业务库只读副本上执行[统计 SQL](cultural-detail-audit.sql)。缺表时先核环境和迁移记录。语句只返回四行汇总。

|列|含义|核对方向|
|---|---|---|
|`total`|该类别主表记录数|与同一时点的内容清单对照|
|`missing_detail`|主表有条目，匹配的扩展表没有该主键|可能是从未录入，必须用历史证据判断|
|`orphan_detail`|扩展记录没有所属主记录|核对外键和历史迁移|
|`wrong_category`|扩展记录指向其他类别的主记录|检查是否迁类、出现一项多段或手工误写|

- [ ] 记录数据来源、采集时点、数据库身份与快照校验结果。先核主键连续性和来源库变迁，再用同一条目的类别、主键、稳定业务特征交叉匹配，避免 ID 复用。
- [ ] 输出四个集合。历史有而当前无、两边均缺、内容冲突或改类、历史不可比。单列跨表孤儿或一项多段的异常。只在本地受控目录留行级对照，仓库只收脱敏汇总。
- [ ] 仅第一类可进入人工复核候选。核实是否有合法删除、后续更正、出处失效。若需要恢复，另开数据变更单，列出逐项前值、候选值、来源、审核流程与按行逆操作。没有证据就保留缺口，不跑 seed、不接入模型补写、不使用旧库覆盖现库。

## B01　吸收现有整改的办法

同一提交下发现另一未提交工作区 `codex/project-audit-remediation`。先用 `git worktree list --porcelain` 定位，分别查看 `git status --short -uall`、`git diff --stat` 与新增文件。未提交内容无法靠分支名称自动取得，其他机器缺少该目录时按下表重建测试即可。

|候选|采用前做什么|不直接移入的部分|
|---|---|---|
|DataTable 隐藏开关、UserList、请求竞态保护|逐项比对 B02，测试乱序搜索、销毁和刷新|把所有页面按钮继续默认打开|
|事务、审核加锁、revision、批量版本|用 B03、C02 的双连接测试验证，补当前审核旧值清空|只校验单条或只锁审核记录的局部保护|
|审核内容及来源快照|照 C04 评估字段完整性和查询条数|逐行读取标题和所有摘要|
|选项接口、分页上限 200、分批获取、WorkbookFactory|核对旧页面 1000 条选项、脚本、大屏，再迁移客户端并加服务端边界|先截断再改客户端，或对整页无界累加|
|V38、模型成本保护、来源失效处理|单独登记校验和、状态变动与影响范围，分别过 C01、E04|自动使大量共享内容退审、将猜测当成审核结论|
|素材、历史文档、无关删除|单独登记，留在原工作区|整树覆盖、清理别人的文件、批量暂存|

## B03　正文与审核同生效

- [x] 诗词、诗人、景点、事件的新增与编辑，以及文化条目新增、编辑、下架都在业务入口开启事务。服务层检查目标是否存在和写入数量，不把失败当作成功。
- [x] 有效编辑后，审核人的 ID 和审批时间写为 SQL `NULL`，备注替换为本次重审原因。已经待审的记录也会清理旧审批字段。
- [x] 审核和发布按同一顺序锁定实体与审核记录。旧客户端的文化发布命令要求治理记录已发布。仅审核通过时调用会返回 409。下架失败时，文化状态和审核状态一并回滚。
- [x] 测试库通过 [integration-schema.sql](../../backend/src/test/resources/integration-schema.sql)、[integration-relations.sql](../../backend/src/test/resources/integration-relations.sql) 和 V29 建立与用例有关的约束。覆盖诗词事件、人物关系、共享来源、重复关联、研学引用和提交保护。
- [ ] 在实际目标库核对主外键、删除规则和升级历史。测试库的约束不能代替现库核查。
- [ ] C02 再把旧入口纳入版本冲突和事件历史。删除前按对象统计影响、二次核实依赖变化留给 D02。

**数据库复核示例**　只在合成样本中使用下列 ID。修改成功应为 `needs_review / 1 / 1`，并显示当次重审原因。

```sql
SELECT status, reviewer_id IS NULL AS reviewer_cleared,
       reviewed_at IS NULL AS time_cleared, review_note
FROM content_review WHERE entity_type = 'poem' AND entity_id = 41;
```
