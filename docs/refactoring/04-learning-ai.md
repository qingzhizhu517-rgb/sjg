# 04　研学、AI 与来源可信度计划

**目标**　任务可以可视化编写，学习成果可追溯，模型回答和赏析遵守来源与发布规则。

**方案**　任务沿用独立发布校验和分享码。检索、生成、缓存、可见性各自验证资格，模型与对象存储用测试替身隔离。

**技术栈**　LearningTaskService、Vue 3、JUnit、SSE、Java HttpClient、MySQL、Node test

---

[目录与进度](README.md) · [重构总计划](00-plan.md) · [工作包与依赖](08-worklist.md) · [接口台账](07-api-register.md)

## 文件与分工

本章覆盖 E01–E05。**主线保留现有任务、匿名成果与模型的兼容测试。E02 是可选的编课界面改造，不能成为后端发布前置。** `J/` 代表 `backend/src/main/java/com/sjg/`，`T/` 代表 `backend/src/test/java/com/sjg/`，`D/` 代表 `display-v2/src/`。

|事项|主要文件|
|---|---|
|任务写入和公开读取|`J/controller/admin/LearningTaskAdminController.java`、`J/controller/pub/PublicLearningTaskController.java`、`J/service/LearningTaskService.java`、`J/dto/LearningSubmissionRequest.java`|
|可视化编排|`admin-frontend/src/views/LearningTaskList.vue`，新增 `admin-frontend/src/components/learning/TaskEditor.vue`、`admin-frontend/src/utils/taskCodec.ts`、`admin-frontend/taskCodec.test.mjs`|
|任务学习端|`D/views/LearningTaskIndex.vue`、`D/views/LearningTaskView.vue`、`D/utils/{learningTaskApi,learningEvidence,learningExport}.js`|
|规则与脚本|`scripts/learning-task-check.mjs`、`scripts/setup-first-learning-task.mjs`、`T/service/LearningTaskServiceTest.java`，新增 `T/integration/LearningTaskFlowIT.java`|
|证据、赏析与对读|`J/service/{KnowledgeRetrievalService,RagRetrievalService,PoemAnalysisService,PoemComparisonService}.java`、`D/components/PoemAnalysis.vue`、`D/views/ReadingWorkspace.vue`|
|对话与用量|`J/service/{ChatService,LlmClient,StreamingOutputBoundary,AiPoemService,AiAuditService,AiMetricsService,InMemoryRateLimitService}.java`、`D/components/AiChatBox.vue`、`D/utils/sse.js`、`admin-frontend/src/views/AiMetrics.vue`|
|增补测试|`T/integration/AnalysisPublicationIT.java`、`T/service/ChatTerminalStateTest.java`、`display-v2/tests/aiTerminalState.test.js`|

## E01　保护旧任务格式

**本批已实现**　编辑接口保留原分享码、创建人和省略的导出模板。修改分享码返回 409，新链接可通过复制为草稿获得。已发布或有草稿、已提交作答的任务禁止删除。删除材料时检查任务正文中的资源和题目引用，包括已下架任务。若正文无法解析，先修复任务数据，再重试删除。详细用例见[首批验收](09-verification.md)。

以下是后续兼容和编课设计。

**先保留旧分享和学生成果。** 任务表的 `contentJson` 是字符串，编辑器内部可用结构化对象，保存仅序列化一次。保留正文与题目中的未知字段、原题 ID、材料 ID、顺序和旧引用格式。无法识别的版本进入只读预览和原文导出，禁止打开后以空模板覆盖。

- [ ] 以 `taskCode=taian-proof-01` 作为隔离测试码，建两份已发布材料、两条真实关联的测试书目。以下是完整的 `contentJson` 内层对象，数字是合成测试 ID，不能当作生产史料或直接导入正式库。
- [ ] 将 JSON 保存为测试夹具 `admin-frontend/contracts/learning-v1.json`，执行 `node scripts/learning-task-check.mjs admin-frontend/contracts/learning-v1.json`，期望通过。前端解码再编码后对对象深比较，包含插入的未知字段。校验库中真实材料存在与否由后端负责。

```json
{
  "version": 1,
  "resources": [
    {"id":"poem-41","entityType":"poem","entityId":41,"title":"望岳","snippet":"齐鲁青未了","sourceIds":[107],"path":"/poems/41"},
    {"id":"spot-52","entityType":"scenic_spot","entityId":52,"title":"泰山","snippet":"隔离样本中的景观记录","sourceIds":[108],"path":"/spots/52"}
  ],
  "steps": [
    {"type":"evidence","title":"辨认原句","prompt":"阅读原诗","questions":[
      {"id":"q1","type":"fact","prompt":"哪几个字点明了地域？","entityRefs":[{"type":"poem","id":41}],"sourceIds":[107]}]},
    {"type":"compare","title":"相互参照","prompt":"对读两种材料","questions":[
      {"id":"q2","type":"compare","prompt":"哪些描述可以互证，哪些仍不能判断？","entityRefs":[{"type":"poem","id":41},{"type":"scenic_spot","id":52}],"sourceIds":[107,108]}]},
    {"type":"reflection","title":"说明依据","prompt":"写出结论和限制","questions":[
      {"id":"q3","type":"reflection","prompt":"仅凭诗句能判定写作地点吗？","entityRefs":[{"type":"poem","id":41}],"sourceIds":[107]}]}
  ]
}
```

- [ ] 将 `q2` 改成 `q1`、比较题只留一个实体、把来源改为 `[107,107]`、把 108 改成未绑定的 109，各生成一份负例。编写本计划时用现有脚本实测，正例通过，四个负例均能被识别。此结果只覆盖结构，不证明实际数据库发布成功。
- [ ] 增加只在真实数据库能识别的场景。来源存在却属于别的实体、材料已归档、文化自身状态未发布、同一实体用 `spot` 和 `scenic_spot` 重复引用、预览样本混入。发布前统一类型并重读实际状态，验证失败保留可编辑草稿和准确错误位置。

### 业务规则

|校验层|准入与拒绝|
|---|---|
|基本信息|分享码匹配 `^[a-z0-9][a-z0-9-]{2,31}$`，标题非空。旧分享码默认锁定。冲突回到编辑页解释，不能覆盖已有任务|
|材料|`poet / poem / scenic_spot / cultural_item / event`。兼容旧 `spot`，先归一化。实体 ID 正整数，标题与摘录有内容，来源 ID 有效且确实绑定，阅读链接限定安全站内路径|
|步骤|`evidence / compare / reflection` 恰好各一次。编辑器固定顺序分别为证据阅读、比较分析、反思表达，每步至少一道题|
|问题|题 ID 任务内唯一，提示非空，每题有实体和来源，题目与材料双向可对应。比较题至少两个不同实体、两个不同来源，不能靠别名和重复 ID 凑足|
|发布|`LearningTaskService.validateForPublish` 为最终判断。占位文字和非法 JSON 禁发。已发布任务普通编辑回草稿，归档任务按既有恢复草稿动作处理|

## E02　可选的编课界面改造

1. **选材**。填标题、城市、目标，按标题搜索已发布材料，勾选引用来源与摘录。显示缺口，保留已选材料。若已有内容库选中条目，允许带入，仍须重新校验。
2. **设计问题**。三种学习步骤各自有问题卡。添加、删除、换序不能重新编号已经保存的题 ID。比较题选中重复的实体或来源时显示具体差几份。
3. **学生视角预览**。用真实阅读样式显示材料、来源与问题，可模拟填写和导出，不创建正式提交。错误摘要点击定位到具体材料或题。
4. **发布与分享**。后台再次校验，成功后复制 `/learn/:taskCode` 的实际公开地址。将“复制为草稿”和“复制分享链接”分开。复制生成新 ID、新任务码、不复制提交记录。高级面板支持 JSON 导入、校验和导出，输入失败不覆盖当前草稿。

- [ ] 以当前旧版 JSON 与可视化版本互读。用第一步选材、第二步删题、第三步校验失败、返回修改、第四步发布的顺序走完。离开时有未保存提示。已发布且有提交时默认引导复制为草稿，原题不重新编排。
- [ ] 发布前被另一管理员归档材料，提示失效的材料名、操作位置与替换入口。对已发布任务再访问时重新验证受限引用，不得把撤下材料的缓存摘录继续公开。保留已有成果及按规则可导出的个人作答。
- [ ] `npm run test:learning-task`、`node --test admin-frontend/taskCodec.test.mjs`、`npm run build:admin`，并在后端跑 `./mvnw -B -Dtest=LearningTaskServiceTest test`。编辑器与后台共用一组正反样本，脚本不代替真实关联校验。

## E03　学生、导出与隐私

先用现有任务与分享链接验证。若执行 E02，再用新编辑器创建的等价任务复跑同一组用例。

- [ ] 两个浏览器上下文使用同一分享链接，作答内容不同，验证 `task_id + session_key_hash` 隔离。相同会话再次保存只更新自己的记录，两个会话互不覆盖。增加同时首次提交、空会话键、非法答案和超过 100000 字符的测试。禁止把会话密钥、完整作答放入日志或 URL。
- [ ] 网络中断、本地存储不可用、刷新、换题后重试、下架和重新发布分别测试。区分“仅保存在此设备”“已同步”和“同步失败”。共享设备提供明确的本机清理动作，清理范围限定本任务，提示不会删除服务器记录。
- [ ] 下载实际 `任务码-学习成果.md`，读取文本核对题名、题 ID 对应答案、题目引用材料与来源交集、个人表述和 AI 反馈标识。题一不得带入只属于题二的 108。任务复制不继承答卷，正式下架不清库。
- [ ] 执行 `node --test display-v2/tests/learning*.test.js`，后端执行 `./mvnw -B -Pintegration -Dit.test=LearningTaskFlowIT verify`。技术验收后请教研人员单独核对题意、材料与来源。匿名提交不直接扩展为实名档案或教师评分系统。

## E04　AI 的证据边界

|能力|必须保持|新增验收|
|---|---|---|
|原诗赏析|原诗已发布才可触发。有效生成结果和再生成沿用自动发布，并展示 AI 身份和原诗来源|原诗修改或归档后，旧结果不能作为当前正文的有效解读。失败、缺密钥、非法 JSON、fallback 均不写入有效缓存|
|检索与证据|`KnowledgeRetrievalService` 与 `RagRetrievalService` 分开检查，分别覆盖 LIKE 和可选全文模式|无来源例外、撤下、断链、私有内容不得作为已核验证据。旧检索通路也不得将其塞回模型上下文。数字命中数不等于可靠来源数|
|诗词对读|只用用户选择的真实、已公开诗词，来源与模型推断明确分区|部分材料不可用时说明哪一首失效，禁止自动替换成无关样本|
|研学反馈|服务器按实际任务和问题解析允许的材料与来源|客户端伪造题目、跨题引文、未发布任务不应得到越权证据|
|诗歌创作|生成作品与历史诗词分开展示|模型文本不充当古籍引文，创作接口不参与普通内容预取|

- [ ] 建立可控模型替身，能返回合法 JSON、非法 JSON、空数据、超时、跨片段内容、成功前暂停。暂停时编辑原诗、变更来源或下架，再恢复模型。提交前重查原诗、生成依据、版本和发布状态，不一致就弃用结果，不能重新公开。
- [ ] 在调用前把规范化的实际模型输入、来源关联与提示模板版本纳入依据指纹。版本重读和短事务写缓存、同步赏析治理记录，网络耗时放在事务外。已有 `poem_analysis.source_hash` 未知的旧缓存单独标识，只有可验证匹配才当作新版证据。避免访问一次就把所有未知旧缓存统一作废并付费重算。
- [ ] 保持 `CURRENT_VERSION = 2`，不靠升全局版本清缓存。禁止对 `GET /api/public/poems/{id}/analysis` 自动预取、探活或无条件失败重试。并发同诗只产生一次允许的生成。旧缓存迁移需要实际依据、预算和明确范围，未经批准不批量生成。
- [ ] `./mvnw -B -Dtest=PoemAnalysisServiceTest,KnowledgeRetrievalServiceTest,PoemComparisonServiceTest,FullTextSearchTest test` 与 `./mvnw -B -Pintegration -Dit.test=AnalysisPublicationIT verify` 均须通过。断言模型调用次数、数据库有效缓存行数、公开结果和证据检索四项一致。

## E05　流式交互、用量和故障

- [ ] 用本地可控 SSE 服务复现以下序列。每条事件按实际名称和数据分别断言。对话现有分支可能在 error 后继续发送 done，先保证客户端不会把失败改成成功，再统一服务端终止语义并保留旧客户端兼容。
- [ ] 给阻塞式模型请求设置有限并发、排队上限、超时和取消传播。现有 `newCachedThreadPool` 在慢上游下需观察线程与内存。用隔离压力测试决定容量，超限明确提示，禁止持有数据库连接等待模型。
- [ ] 保留输入长度与历史角色约束、跨片段输出过滤、Markdown 净化、客户端地址解析、限流和匿名审计。AI 指标仅展示聚合。监测成功率、超时、首字时延、证据数、反馈、模型调用数和缓存命中。未获得真实计价依据时只统计次数，不能展示虚构费用。
- [ ] 批量赏析入口默认不新增。若以后需要，先预览目标数、已缓存数、可能的新调用数、限额、停止方式和操作者。缺有效密钥时给出不可用说明，普通阅读、后台编辑和导出继续可用。

|注入事件|客户端与服务端共同预期|
|---|---|
|evidence → delta → delta → done|证据与原文可点，文字按序合并，结束一次，允许反馈|
|delta → error → done|保留已读片段并明显提示中断，不能出现成功确认，不重复请求|
|无 done 直接断流、非法事件、分隔符跨包|能够收尾，不永久转圈，错误有说明，不将异常内容写为可信证据|
|取消、离开页面、第二次提问|旧流不污染新答案，释放连接与线程。审计区分取消与失败|
|429、无密钥、上游超时|不自动重试付费操作，提供阅读或查看来源的退路|

执行 `npm run test:ai-eval`、`node --test display-v2/tests/sse.test.js display-v2/tests/chatEvidenceContract.test.js display-v2/tests/aiTerminalState.test.js`，以及 `./mvnw -B -Dtest=ChatTerminalStateTest,ChatServiceProvenanceTest,LlmClientStreamCompletionTest,StreamingOutputBoundaryTest,AiAuditServiceTest,AiMetricsServiceTest test`。独立记录替身验证与真实供应商联调，后者仅在有有效配置、授权和费用上限时执行。

**交付边界**　任务编排、匿名成果、赏析资格、流式交互分开合入。故障时可分别关闭新建任务、生成、反馈或对读，保留合规阅读与已有成果。回退不能恢复失效证据、清空分享码或丢弃已写入的作答。
