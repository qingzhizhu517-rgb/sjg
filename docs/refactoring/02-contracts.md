# 02　接口、数据模型与审核一致性计划

**目标**　让调用方明确知道正在编辑什么、操作针对哪一版、为何可见或受阻。

**方案**　同一 Spring Boot 应用内按业务用例组织命令、查询、审核和证据，沿用旧路径并渐进扩展。先统一所有写路径的版本推进，再切换严格校验。

**技术栈**　Spring MVC、Spring Security、MyBatis-Plus、MySQL、springdoc、OpenAPI 3.1、openapi-typescript

---

[目录与进度](README.md) · [重构总计划](00-plan.md) · [工作包与依赖](08-worklist.md) · [接口台账](07-api-register.md)

## 服务边界和文件

本章覆盖 B04、C01–C06，给管理端、学习任务和展示端提供稳定的契约。`J/`、`T/`、`M/` 分别指 `backend/src/main/java/com/sjg/`、`backend/src/test/java/com/sjg/`、`backend/src/main/resources/db/migration/`。新增名称均为提案。

|职责|改动位置与边界|
|---|---|
|内容写入|`J/controller/admin/PoemController.java`、`J/service/PoemService.java`。新增 `J/dto/PoemWriteRequest.java`、`J/dto/WriteReceipt.java`，显式列出允许修改的属性|
|审核与状态|`J/service/ContentReviewService.java`、`J/service/BatchContentReviewService.java`、`J/service/ContentGovernanceCleanupService.java`、`J/entity/ContentReview.java`、`J/mapper/ContentReviewMapper.java`、`J/dto/BatchReviewRequest.java`|
|工作台查询|新增 `J/controller/admin/ReviewQueueController.java`、`J/service/ReviewQueueQuery.java`、`J/dto/ReviewQueueItem.java`、`J/dto/ReviewDetail.java`。只读取必要数据，不改变审核|
|来源和选择器|`J/controller/admin/ContentReviewController.java`。新增 `J/controller/admin/AdminLookupController.java`、`J/service/SourceImpactService.java`。复用 `J/dto/SourceSummary.java` 和现有来源表|
|迁移与留痕|候选 `M/V38__content_revision.sql`、`M/V39__review_event.sql`，新增 `J/entity/ReviewEvent.java`、`J/mapper/ReviewEventMapper.java`。改 `J/ops/ReleaseMigrationRunner.java`、`scripts/migration-check.mjs` 与相应用例|
|公共边界|沿用 `J/dto/Result.java`、`J/dto/PageResult.java`、`J/config/GlobalExceptionHandler.java`、`J/config/SecurityConfig.java`。鉴权、业务异常、流各有适配层|
|客户端|`admin-frontend/src/api/index.js` 保留唯一 axios 拦截层，新增同目录 `schema.d.ts`、`poems.ts`、`reviews.ts`、`sources.ts`、`index.d.ts` 和 `admin-frontend/tsconfig.contract.json`。共享 `shared/index.js` 与 `shared/index.d.ts`|
|测试|新增 `T/integration/{OpenApiContractIT,ReviewConcurrencyIT,ReviewHistoryIT,ReviewQueueIT,SourceImpactIT}.java`、`scripts/api-contract.test.mjs`、`admin-frontend/contracts/type-cases.ts`。沿用 `T/service/{ContentReviewServiceTest,BatchContentReviewServiceTest}.java`|

应用内的调用次序为 HTTP 身份解析 → 请求校验 → 用例服务事务 → 领域规则与 mapper → 查询回执。审核从认证上下文取真实用户，禁止请求体指定审核人。读模型按页批量组装。编辑服务与审核服务共用同一套状态规则，避免两者互相调用形成环。初期在原包内抽小类，不先做目录大迁移。边界稳定后可单独在测试侧评估 [Spring Modulith 模块验证](https://docs.spring.io/spring-modulith/reference/verification.html)，用于检查循环和跨模块访问。

## B04　冻结真实接口基线

- [ ] 从隔离后端用管理员测试身份读取 `/v3/api-docs`，保存脱敏后的 OpenAPI、实际请求响应样例、调用方及提交号。生产环境维持文档访问限制，任何令牌不落入仓库。
- [ ] 以 HTTP 方法和归一化路径为主键，对照[接口台账](07-api-register.md)。初始 65 条路径、85 项操作。44 个成功响应类型名含 Map，41 个 operationId 带数字后缀。该数字反映文档，不等于 44 个接口都应重写。
- [ ] 将 `scripts/setup-first-learning-task.mjs`、`scripts/release.mjs`、上传脚本、三前端与运维手册纳入消费方。直接匹配不到的八个管理操作保留。后续新增操作填入独立变更清单，禁止把 85 设成永远不能增减的硬编码阈值。
- [ ] 新建契约测试，使用下面的提取函数核对差集、媒体类型、operationId 唯一性、DTO 及真实 HTTP。首轮应暴露来源 201、文化 409 与“仅 200”声明间的差异。先让测试守住变更范围，再逐域消除存量差异。

```js
import assert from 'node:assert/strict'
export function operations(schema) {
  const verbs = new Set(['get', 'post', 'put', 'delete', 'patch', 'head', 'options', 'trace'])
  return Object.entries(schema.paths).flatMap(([path, item]) =>
    Object.entries(item).filter(([verb]) => verbs.has(verb)).map(([verb, op]) => ({
      key: verb.toUpperCase() + ' ' + path,
      id: op.operationId,
      statuses: Object.keys(op.responses || {}).sort()
    }))
  )
}
export function assertPilot(schema) {
  const rows = operations(schema)
  const byKey = new Map(rows.map(row => [row.key, row]))
  assert.equal(byKey.size, rows.length)
  assert.ok(byKey.get('POST /api/admin/source-documents')?.statuses.includes('201'))
  assert.ok(byKey.get('PUT /api/admin/cultural/{id}/status')?.statuses.includes('409'))
  assert.equal(byKey.get('GET /api/admin/review-queue')?.id, 'listReviewQueue')
}
```

## C01　只做可兼容扩展

- [ ] 确认三个位置的数字和校验和一致或有解释。包括仓库迁移目录、所有在途工作树、实际环境 `_sjg_release_migration` 与 `information_schema`。当前检出最高见 V37，另一个工作树已有 V38 草案。下述序号是候选，发现占用改用可用新号，已执行的文件永不改写。
- [ ] 复核 V38 两列。`content_review.revision BIGINT NOT NULL DEFAULT 1` 代表从引入日起的当前修订序号。`poem_analysis.source_hash CHAR(64) NULL` 标识生成依据，存量保持未知。禁止猜填哈希、回算虚构审核历史或集体触发生成。
- [ ] V39 候选只追加 `review_event`。建议列为 `id`、`review_id`、`entity_type`、`entity_id`、`revision_before`、`revision_after`、`action`、`from_status`、`to_status`、`actor_kind`、`actor_id`、`reason_code`、`review_note`、`request_id`、`created_at`。设置 `(review_id, revision_after)` 唯一及 `(entity_type, entity_id, created_at, id)` 时间线索引。若清理当前记录，保留历史事件的稳定标识，禁止级联抹掉历史。普通查询不返回内部审核人或备注。
- [ ] 用空测试库、已有 V37 的测试库、已加一列但无迁移记录的中断库、校验和冲突库验证。正确结构重复执行无变化，错误类型或校验和冲突立即中止。MySQL DDL 按分步检查点恢复，不能假定多条 DDL 一起回滚。
- [ ] 核对发布器现仅列 V35 和 V36，脚本静态检查与实际执行清单不同，V37 含内容操作。为新迁移列出独立白名单、锁、校验和、结构后置检查与审计记录。部署账号与应用读写账号分开，禁止自动补跑 V27–V37 及 seed。
- [ ] 跑 `npm run test:migrations`、`npm run check:migrations`、`python3 scripts/apply_migration_test.py` 和集成环境两次升级演练。新增 SQL 要经实际选用的执行器验证，不能只用另一种客户端跑通。

建议先查下列结构摘要。不存在迁移登记表时单独记录环境来源，禁止在预检阶段顺手建表。

```sql
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND ((TABLE_NAME = 'content_review' AND COLUMN_NAME = 'revision')
    OR (TABLE_NAME = 'poem_analysis' AND COLUMN_NAME = 'source_hash')
    OR TABLE_NAME = 'review_event')
ORDER BY TABLE_NAME, ORDINAL_POSITION;
```

## C02 和 C03　并发、审核、历史

### 权威状态

|情形|合法动作与公开规则|
|---|---|
|无记录或 `draft`|创建或提交待审核。无治理记录不得出现在公开查询|
|`needs_review`|可核对并通过。无来源允许完成核对，单条发布仍需有效来源|
|`approved`|发布前重查权限、实体、版本和来源。此时前台仍隐藏|
|`published`|公开读取还需满足实体门槛。可归档。编辑受治理正文后立即回待审，前台隐藏|
|`archived`|不提供无条件再次发布，若允许修改则按编辑规则重审。新“恢复”动作另行评审|
|文化条目|公开必须同时满足文化自身与审核均发布。编辑落 `draft + needs_review`，发布同步为双发布，归档同步隐藏，旧状态接口不得旁路|
|例外|批量操作可明确确认“来源待补充”，记录来源缺口并在公开端标示。已发布原诗的有效 AI 赏析延续自动发布。研学任务遵循独立校验|

八种受治理对象为 `dynasty / poem / poet / scenic_spot / event / cultural_item / poem_analysis / poet_relation`。后两种中的 AI 赏析由生成路径负责资格判断，普通编辑页不可把 AI 辅助材料当成原始来源。缺实体的审核行显示数据异常与排查入口，禁止盲目发布。

- [ ] 建两个真实独立连接和确定性的同步点。同一审核版本 v 由甲打开、乙编辑、甲通过，期望甲收到 409，乙的内容仍待审。第二组交换提交顺序，再覆盖同一项两次通过、同批重复 ID、来源并发改动、归档与发布竞争、删除与审核竞争。不能用线程休眠推测顺序。
- [ ] 规定所有写入口遵循同一个锁定次序。涉及共用书目时先按来源 ID 锁定书目，按实体类型和 ID 排序锁定正文，再锁相应审核和关联行。只有 reviewId 的批量操作先无锁解析归属，再加锁复验。不得有路径先占审核锁再反向申请正文锁。事务内不执行模型、OSS 或浏览器请求。
- [ ] 对正文变更、实质来源变更、审核状态变更都推进版本。已待审再编辑同样推进。按原状态和版本条件更新，受影响行数必须为一。新增无旧记录时依赖实体唯一约束，冲突重读后明确失败。审核人、时间和空备注显式赋值。
- [ ] 在同一事务追加事件。人工操作记录服务端身份，系统生成标明系统。批量一次通过并发布产生两个连续版本事件，第二次流转读本事务递增后的版本。任意一步失败整条回滚，不污染其他条目。
- [ ] 把新旧写端和定时脚本全部登记。过渡版先让所有后台写路径都能推进版本，前端读取并回传。新流程从第一天要求版本。旧端缺版本期间只允许受控单写或只读，不能承诺其具备并发保护。试点对象所有写端验证完再强制要求版本。保留旧读取，并为旧客户端返回明确升级提示。

条件更新示意适用于已有审核记录，由 MyBatis 绑定参数。建档、编辑重审、审核通过和发布分别决定取值，不接收客户端传入的 reviewerId。

```sql
UPDATE content_review
SET status = ?, reviewer_id = ?, reviewed_at = ?, review_note = ?,
    revision = revision + 1, updated_at = CURRENT_TIMESTAMP
WHERE id = ? AND entity_type = ? AND entity_id = ?
  AND status = ? AND revision = ?;
```

**验收**　在 `backend/` 执行 `./mvnw -B -Pintegration -Dit.test=ReviewConcurrencyIT,ReviewHistoryIT verify`。两位审核人不能同时成功，陈旧版本不能发布。主动让历史插入失败，检查正文、版本、审核、来源、文化状态都保持原值。记录锁等待与死锁情况，不对未知结果做无条件自动重试。
## C04　试点接口如何演进

优先沿用现有路径。以下是拟交付契约，尚未上线。只有读模型或输入语义改变明显时才增加独立操作。现有 `/api/admin/**` 继续全部要求 admin，新增地址继承相同保护。每次只调整本批触及的 operationId 并登记旧名。

|接口与建议 operationId|具体决定|
|---|---|
|`POST /api/admin/poems` · `createPoem`|保留 200、外层 Result 和 `data.message`，旧 Map 改专用回执。先核对消费者能容忍新增字段。严格依赖 Map 字符串值的消费者尚未迁移时，用独立 `POST /api/admin/poem-edits` 过渡|
|`GET /api/admin/poems/{id}` · `getAdminPoem`|保留原扁平字段，增加可选审核摘要。新编辑器优先同一次读取正文与对应版本，防止用新版本提交旧正文|
|`PUT /api/admin/poems/{id}` · `updatePoem`|旧字段位置不变，新增 `expectedRevision`。禁止客户端写创建时间、审批人或状态，清空关联与漏传字段分别处理。响应沿用新增回执|
|新 `GET /api/admin/review-queue` · `listReviewQueue`|`page,size,keyword,entityType,status,missingSource,region`，只开放支持的组合。按更新时间倒序再按 reviewId 排，页内无重复。返回 `Result<PageResult<ReviewQueueItem>>`|
|新 `GET /api/admin/review-queue/{reviewId}` · `getReviewDetail`|一次读取标题、摘要、可核对的正文、作者地点、来源定位、版本和历史。快照中若版本变化则重读，不能将两版拼成一条|
|新 `GET /api/admin/review-queue/summary` · `getReviewSummary`|和队列共用筛选条件，提供待审、已通过待发布、缺来源三个精确计数。导入失败无可追溯批次前不显示|
|`GET /api/admin/content-reviews` 与单条 GET|老队列继续兼容，单条可补版本。使用者切换前不得删除旧字段|
|`PUT /api/admin/content-reviews/{entityType}/{entityId}` · `transitionReview`|仍按实体定位，入参 `status,reviewNote,expectedRevision`。审核人从服务端取。响应给新状态和新 revision，必要时再读详情|
|`POST /api/admin/content-reviews/batch-approve` · `approveReviewBatch`|沿用 `reviewIds,reviewNote,allowUnreferenced`，扩展 `expectedRevisions`。键为审核记录 ID 的十进制字符串。沿用按项结果、成功数和失败数|
|`PUT /api/admin/cultural/{id}/status`|先移出普通列表发布按钮。过渡期仍校验发布门槛，不能将旧下架意图偷换成永久归档。待调用方核实再决定弃用|
|新 `GET /api/admin/deletion-impact/{entityType}/{entityId}`|D02 读取影响范围、最新版本或影响摘要、可否执行和理由。删除时服务端重新计算，条件不符返回 409|

### 最小外部模型

`PoemWriteRequest` 允许 `title, content, poetId, dynastyId, spotId, annotation, background, audioUrl, videoUrl, sentimentTags`。更新时加 `expectedRevision` 和可选的明确清空字段列表。字段长度取现有 DDL，外键必须存在，空白正文拒绝。示例的行号 1、实体 41、审核记录 8 互不替代。版本号均是设计样本。

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "message": "更新成功",
    "entityType": "poem",
    "entityId": 41,
    "reviewId": 8,
    "title": "望岳",
    "revision": 7,
    "reviewStatus": "needs_review",
    "publicVisible": false,
    "sourceCount": 1,
    "availableActions": ["view", "edit", "approve"],
    "blockers": []
  }
}
```

`ReviewQueueItem` 复用回执中的实体、版本、可见性和动作字段，补充 `summary,updatedAt,sourcePending`。`ReviewDetail` 再返回有类型的正文、来源数组和历史分页。`blockers` 元素为 `{action,code,message}`。`publicVisible` 由真实公开资格规则计算，不由前端仅据 `reviewStatus` 推断。`availableActions` 负责提示，写入时服务端重新校验。上传、账户与研学状态使用各自的模型。

```json
{
  "reviewIds": [8, 12],
  "expectedRevisions": {"8": 7, "12": 4},
  "reviewNote": "核对题名、原文及出处",
  "allowUnreferenced": false
}
```

- [ ] 先跑 `ReviewQueueIT`。建立同名异作者、缺实体、跨类型、残缺来源、同秒更新、超过一页的样本。核对标题、精确总数、筛选结果、来源数量和状态。分页先按完整筛选条件取 ID，禁止仅过滤本页数据。
- [ ] 按类型批量取摘要，按类型和实体 ID 聚合来源。列表不加载全量正文或事件历史。固定实体类型集合时，20 行和 100 行的 SQL 次数不得随行数线性增加。建议初始预算为一次总数、一次分页、每个实际类型最多一次摘要、一次来源聚合，额外查询要附 SQL 说明。
- [ ] 对慢查询看实际执行计划。根据结果评估审核状态与更新时间、来源实体组合键索引，先查现有唯一键、重复和历史 NULL，不在存量冲突未解决时直接加唯一约束。排序和检索字段用白名单，参数绑定。
- [ ] 控制重复写。一次点击仅发一次，提交状态未知先查询实际结果。对创建和导入引入请求标识前，必须定义服务端持久去重范围和冲突规则，禁止仅凭标题自动合并。普通更新依赖 revision，流转冲突须重新核对。

## C05　来源、归属与选项

- [ ] 复用 `GET /api/admin/source-documents?page=1&size=20&keyword=诗词`。输入去抖、关键字变更回第一页、翻页保留已选、丢弃迟到响应。组合框只持有选项摘要和稳定主键。测试第 107 条、同名不同作者、短时断网、连续输入。既有链接用 `GET /api/admin/source-links/{entityType}/{entityId}` 回显。
- [ ] `POST /api/admin/source-links` 从当前上下文携带 `entityType,entityId,sourceDocumentId,locator,quote,note` 和 `expectedRevision`。保留旧端 HTTP 201 与 `data.id`，添加关联成功后的新版本或强制重读。重复关联提示已有定位，不能重复加一条。不得虚构引文或页码。
- [ ] 将书目的编辑影响独立处理。拟新增 `GET /api/admin/source-documents/{id}/impact`。显示引用实体、已公开数、关联任务和需要复核的生成内容。默认不自动改写共享书目。单条纠错优先新建经核对的书目，明确替换哪条关联，保持旧书目供别处使用。新增 `PUT /api/admin/source-links/{linkId}` 时核验旧实体和 revision，保留原关联的审计信息。
- [ ] 正文依据、定位、引文或绑定实质变化，建议使受影响正文重新待审并失效相关证据。**这属于拟定业务规则**，共享书目原地修订需内容负责人确认具体受影响列表才可执行。未确认时阻止高影响操作，继续允许独立录入和预览。禁止静默批量下线、自动通过或给无来源例外补造依据。
- [ ] 新增或复核 `GET /api/admin/lookups/poets`、`/api/admin/lookups/dynasties`、`/api/admin/lookups/spots`。接受 `keyword,page,size` 和选中 ID 回显，返回 `id,label,secondaryText,reviewStatus`。只需已发布朝代时复用 `/api/public/dynasties`。不再为一个下拉框加载整条时间线。
- [ ] 先迁移曾经请求 1000 条的页面和脚本，分别测 199、200、201 条与多页。再统一分页上限，旧调用不得静默截断。新接口建议默认 20、最大 200，非法参数返回 400 和字段提示，批量审核仍最多 100。

## C06　类型、错误与前端边界

|HTTP 情形|处理与断言|
|---|---|
|200 / 201|JSON 业务成功仍为 `code=200`，来源创建和关联实测/代码有 201。透过共享 `unwrapResult` 一次后得到 payload，禁止再次读 `.data`|
|400 / 404|明确字段错误、对象不存在。保留草稿，404 允许返回原筛选列表。旧错误体先记录实际 code，再渐进对齐|
|401 / 403|前者清本地过期令牌并去登录，后者保留会话提示无权。兼容过滤器的独立错误体|
|409|建议稳定原因码 `STALE_REVISION / MISSING_SOURCE / INVALID_TRANSITION / IMPACT_CHANGED`。新字段可选，旧 `message` 仍可读。对比新旧信息，再由编辑重新选择，禁止自动覆盖|
|429 / 超时 / 5xx|有 `Retry-After` 时显示等待时间。只对确认幂等的读取有限重试，写入结果不确定先查状态。服务异常只显示安全文案和跟踪号|
|SSE、上传|事件流单独解析，文件使用 FormData。不能套用普通 JSON 生成客户端|

- [ ] 使用 [openapi-typescript 官方说明](https://openapi-ts.dev/introduction) 支持的 OpenAPI 输入。将上次验证过的 `7.13.0` 作为候选锁定版本，先做依赖扫描。生成物和本地脱敏契约一一对应，CI 重新生成后检查差异。普通构建无需连真实后台。
- [ ] `admin-frontend/package.json` 拟增加 `api:generate` 和 `typecheck:contracts`，命令分别为 `openapi-typescript contracts/admin.openapi.json -o src/api/schema.d.ts`、`tsc --noEmit -p tsconfig.contract.json`。类型检查范围先限试点 TS 与契约样例，老 Vue 文件分批转换，后续再启用 `vue-tsc`。新 TS 必须包含在 lint 和 CI 中。
- [ ] 给实际已解包的 `api/index.js` 配套声明，避免调用方以为拿到了 `AxiosResponse`。禁止把 `any` 或二次断言当兼容方案。对 DTO 的缺字段、错类别、错误版本类型写负例。以下为编辑器内部的最小类型样例，完整字段按第一章和第三章扩展。旧 PUT 允许仅有公共项，**明确替换详情**才要求匹配的详情形状。

```ts
type DetailByCategory = {
  festival: { festivalDate: string }
  craft: { materials: string }
  literature: { genre: string }
  food_opera: { subCategory: string }
}
type ReplaceDetail = {
  [K in keyof DetailByCategory]: {
    category: K
    detailAction: 'replace'
    detail: DetailByCategory[K]
    expectedRevision: number
  }
}[keyof DetailByCategory]

const good: ReplaceDetail = {
  category: 'craft', detailAction: 'replace', detail: { materials: '葫芦' }, expectedRevision: 7
}
// @ts-expect-error 工艺不能携带节庆字段
const bad: ReplaceDetail = { category: 'craft', detailAction: 'replace', detail: { festivalDate: '正月' }, expectedRevision: 7 }
// @ts-expect-error 主动替换必须携带详情
const empty: ReplaceDetail = { category: 'craft', detailAction: 'replace', expectedRevision: 7 }
void [good, bad, empty]
```

- [ ] 执行 `node --test scripts/api-contract.test.mjs`、`npm --prefix admin-frontend run api:generate`、`npm --prefix admin-frontend run typecheck:contracts`、`npm run test:shared`、`npm run test:admin-contract`、`npm run build:admin`。临时放宽联合类型时应出现未使用的 `@ts-expect-error`，恢复后全部通过。后端同样拒绝越界输入，TypeScript 只保护开发期。
- [ ] 每包单独归档改变的请求样例、响应差异与回退版本。C01 结构、C02 写保护、C03 留痕、C04 查询、C05 选项、C06 类型分别审阅。API 新增数量单列，原 85 项状态逐项更新。
### 本章后端交付检查

完成对应 IT 类后，在 `backend/` 运行以下命令。检查 Failsafe 报告五个类均真实执行，不能只看总退出码。

```bash
./mvnw -B -Pintegration -Dit.test=OpenApiContractIT,ReviewQueueIT,SourceImpactIT,ReviewConcurrencyIT,ReviewHistoryIT verify
```

期望 OpenAPI 明确 201 与 409，队列标题和计数与库一致，查询次数按类型有界，共用书目引发的状态变化仅覆盖确认范围，两个并发审核只有一次成功且本次历史可追溯。
## 版本保护不能漏掉直接写库的旁路

C02 上线前按这张表核对入口。强制版本保护按已经完成的实体类型逐批开启。只给审核按钮加版本号仍可能批准旧内容。

|入口|当前实现中需检查的点|兼容处理与回归|
|---|---|---|
|正文 create、update 和 Excel 导入|四个服务各自写 mapper，导入可能跳过空标题或名称行|新建生成初始治理记录。普通修改递增并重审。导入结果区分空行、缺字段、重复和实际插入数，不能以扫描行数当成功数|
|文化条目旧状态 PUT|直接修改 `cultural_item.status`，下架再发起重审|读取旧端完整语义，版本保护覆盖双表。未获审核发布资格不得由旧按钮改变可见性|
|旧诗人头像 I39|`PoetService.updateAvatar` 先读完整实体，事务内上传 OSS，随后更新和退审|先上传到受控目录，短事务重读并核版本，只改允许的头像列。事务失败登记未引用对象。上传期间另一人改简介，旧对象不得写回覆盖新简介|
|删除景点 I50|`SpotService.delete` 直接把引用诗词的 `spot_id` 清空，未逐条经过 `PoemService.update`|预览列出被解绑诗词，锁定后复核。每条已变更诗词推进版本，重算公开关联和统计。若要把这些诗一并退审，先明确影响并确认。未决定时阻止有争议的批量解绑|
|来源修改和关联 I42、I43|`ContentReviewService.updateSource/linkSource` 修改书目或关联，当前未统一推进被引用实体版本|区分新建无引用书目与变更已绑定证据。后者必须使旧审核版本失效，不能强制替全部引用对象重新发布|
|AI 赏析生成与再生成 I27、I78|`PoemAnalysisService` 的缓存写入和治理记录处理可能分别失败，部分异常只记日志|模型调用后在独立 Spring Bean 的短事务中复核原诗并同步写缓存、自动发布记录与历史。故意让审核写失败，已有缓存保持原值，无新记录对外可见|
|物理删除及批量级联|删除诗人、关联诗词、人物关系涉及多种对象。清理当前审核行后版本号不再可查|删除事件保留稳定业务键与最后版本。旧请求重放返回明确不存在或冲突，不能创建孤立审核行|

### C05 的并发去重样本

`V27__content_provenance.sql` 的唯一键为 `(entity_type, entity_id, source_document_id, locator)`，其中 `locator` 可空。当前 `linkSource` 先查后插。空定位和并发场景需单独验证，不能只凭存在唯一索引就认定不会重复。

- [ ] 同一条目、同一书目分别发送省略定位、null、空字符串、空格、相同页码和不同页码。拟把无定位的前三种空值与纯空白统一为同一业务含义，不虚构文字定位。不同有效页码允许并存。
- [ ] 首期所有关联写入先锁同一实体再查重，对历史 NULL 用明确的 IS NULL 条件。两个独立请求同时提交同一定位，最终只有一条有效关联，一次版本推进，后到者返回可解释的重复或版本冲突。
- [ ] 如果历史已有冲突，先只读列出关联 ID 与影响范围。保留各自的引用摘录和说明，等待内容复核。决定是否收紧数据库约束前，确认旧脚本、批量写入和既有数据均兼容。
