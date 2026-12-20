# 附录一　85 项现有接口迁移台账

[目录与进度](README.md) · [重构总计划](00-plan.md) · [工作包](08-worklist.md) · [首批验收](09-verification.md) · [验收矩阵](06-verification-release.md)

## 怎么使用这张表

基线 `9d50a0c`。按 HTTP 方法与路径统计，65 条路径共 85 个操作，管理 57、认证 3、公开 25。`I01–I85` 是本次迁移台账行号，和业务 ID、operationId 都无关。每行给出一个主要处理包和一个最低验收场景，其他涉及的测试同样需要执行。新增操作在[第二章](02-contracts.md)和[第三章](03-admin.md)登记，不混入旧基线。

本表由上轮已认证的本地 OpenAPI 3.1.0 导出并补查源码。管理端 Vue 直接调用覆盖 49/57，行号只对该提交有效。大屏指 `sjg-datav/src/api/index.ts`，建课指 `scripts/setup-first-learning-task.mjs`，发布指 `scripts/release.mjs`。管理侧记录直接调用位置，公开侧列代表性消费方，均不代表真实流量。

所有操作的文档当时只声明 200，44 个成功响应名含 Map，41 个 operationId 带数字后缀。不要用这一声明替代接口实际 HTTP 和错误体。来源创建、绑定、文化状态冲突、SSE、上传、429 单独保留样例。

基线八个未见管理页直调的操作为 I04、I15、I27、I28、I30、I36、I39、I48。推荐先复用四种详情读取和单项审核，在批量赏析、状态和头像上传上核对脚本与成本。没有任何一项因此自动删除。认证改密 I58 单独归档。

**首批差异**　HTTP 方法和路径保持不变。I04 已由 `ContentGovernance.vue` 按实体定位审核记录。文化状态接口保留下架和旧客户端兼容语义。管理表单、无效 ID、来源重复、研学保护及账号状态冲突的具体响应见[首批验收](09-verification.md)。表中的静态调用数和源码行号保留评估时口径。

## 管理 · 57 项

|序号|方法与路径|用途及当前 operationId|调用线索|主工作包与验收|兼容或调整|
|---|---|---|---|---|---|
|I01|`GET /api/admin/ai-metrics/summary`|查询 AI 运行概览 · `summary`|AiMetrics.vue:32|E05 · Q14|汇总脱敏与时间窗|
|I02|`GET /api/admin/content-reviews`|分页查询审核记录 · `listReviews`|ContentGovernance.vue:267、发布脚本探测|C04 · Q04|兼容旧队列与实体读取|
|I03|`POST /api/admin/content-reviews/batch-approve`|批量审核通过并发布 · `batchApprove`|ContentGovernance.vue:203|C08 · Q07|逐项版本、原子流转和例外留痕|
|I04|`GET /api/admin/content-reviews/{entityType}/{entityId}`|查询实体审核记录 · `getReview`|未见直接调用|C04 · Q04|兼容旧队列与实体读取|
|I05|`PUT /api/admin/content-reviews/{entityType}/{entityId}`|流转审核状态 · `transition`|ContentGovernance.vue:375|C02 · Q06|版本冲突与真实审核人|
|I06|`GET /api/admin/cultural`|分页查询文化条目（含草稿） · `list_5`|CulturalList.vue:116|D05 · Q01|四种专属详情与双状态|
|I07|`POST /api/admin/cultural`|创建文化条目 · `create_5`|CulturalList.vue:145|D05 · Q01|四种专属详情与双状态|
|I08|`GET /api/admin/cultural/{id}`|查询条目详情（含扩展字段） · `getById_4`|CulturalList.vue:126|D05 · Q01|四种专属详情与双状态|
|I09|`PUT /api/admin/cultural/{id}`|更新文化条目 · `update_5`|CulturalList.vue:144|S02 · Q01|先修旧 PUT，缺字段不得删除|
|I10|`DELETE /api/admin/cultural/{id}`|删除文化条目 · `delete_5`|CulturalList.vue:166|D02 · Q08|先算级联或解绑影响，写时再核对|
|I11|`PUT /api/admin/cultural/{id}/status`|发布/下架切换 · `updateStatus`|CulturalList.vue:150|B03 · Q02|下架与退审同事务。未过审直发返回 409|
|I12|`GET /api/admin/events`|分页查询历史事件列表 · `list_4`|EventList.vue:70|D04 · Q08|事件编辑重审与时间线|
|I13|`POST /api/admin/events`|创建历史事件 · `create_4`|EventList.vue:94|D04 · Q08|事件编辑重审与时间线|
|I14|`POST /api/admin/events/import`|批量导入事件 · `importExcel_3`|EventList.vue:118|D06 · Q09|真实 xls、xlsx 与失败恢复|
|I15|`GET /api/admin/events/{id}`|查询历史事件详情 · `getById_3`|未见直接调用|D04 · Q08|事件编辑重审与时间线|
|I16|`PUT /api/admin/events/{id}`|更新历史事件 · `update_4`|EventList.vue:93|D04 · Q08|事件编辑重审与时间线|
|I17|`DELETE /api/admin/events/{id}`|删除历史事件 · `delete_4`|EventList.vue:109|D02 · Q08|先算级联或解绑影响，写时再核对|
|I18|`GET /api/admin/learning-tasks`|分页查询学习任务 · `list_3`|LearningTaskList.vue:81、建课脚本|E01 · Q11|保留旧任务和分享契约，编排界面单列|
|I19|`POST /api/admin/learning-tasks`|新建任务 · `create_3`|LearningTaskList.vue:118、建课脚本|E01 · Q11|保留旧任务和分享契约，编排界面单列|
|I20|`GET /api/admin/learning-tasks/{id}`|查询任务详情 · `get`|LearningTaskList.vue:101|E01 · Q11|保留旧任务和分享契约，编排界面单列|
|I21|`PUT /api/admin/learning-tasks/{id}`|更新任务 · `update_3`|LearningTaskList.vue:117|E01 · Q11|保留旧任务和分享契约，编排界面单列|
|I22|`DELETE /api/admin/learning-tasks/{id}`|删除任务与关联提交 · `delete_3`|LearningTaskList.vue:155|D02 · Q08|先算级联或解绑影响，写时再核对|
|I23|`POST /api/admin/learning-tasks/{id}/copy`|复制为草稿 · `copy`|LearningTaskList.vue:129|E01 · Q11|保留旧任务和分享契约，编排界面单列|
|I24|`PUT /api/admin/learning-tasks/{id}/status`|调整任务发布状态 · `status`|LearningTaskList.vue:143、建课脚本给出人工命令|E01 · Q11|发布校验、恢复草稿、下架|
|I25|`GET /api/admin/poems`|分页查询诗词列表 · `list_2`|PoemList.vue:100|C07 · Q05|按真实诗词 ID 和审批状态继续|
|I26|`POST /api/admin/poems`|创建诗词 · `create_2`|PoemList.vue:105|C04 · Q04|兼容 message 并回传实体、审核、版本|
|I27|`POST /api/admin/poems/analysis/batch`|批量生成赏析 · `startBatch`|未见直接调用|E04 · Q13|保留受限批任务，禁止自动新增入口|
|I28|`GET /api/admin/poems/analysis/batch/status`|批量任务状态 · `batchStatus`|未见直接调用|E04 · Q13|保留受限批任务，禁止自动新增入口|
|I29|`POST /api/admin/poems/import`|批量导入诗词 · `importExcel_2`|PoemList.vue:129|D06 · Q09|真实 xls、xlsx 与失败恢复|
|I30|`GET /api/admin/poems/{id}`|查询诗词详情 · `getById_2`|未见直接调用|C07 · Q05|按真实诗词 ID 和审批状态继续|
|I31|`PUT /api/admin/poems/{id}`|更新诗词 · `update_2`|PoemList.vue:104|C04 · Q04|兼容 message 并回传实体、审核、版本|
|I32|`DELETE /api/admin/poems/{id}`|删除诗词 · `delete_2`|PoemList.vue:120|D02 · Q08|先算级联或解绑影响，写时再核对|
|I33|`GET /api/admin/poets`|分页查询诗人列表 · `list_1`|PoemList.vue:134、PoetList.vue:83|D03 · Q08|诗人、头像与人物关系联动|
|I34|`POST /api/admin/poets`|创建诗人 · `create_1`|PoetList.vue:109|D03 · Q08|诗人、头像与人物关系联动|
|I35|`POST /api/admin/poets/import`|批量导入诗人 · `importExcel_1`|PoetList.vue:135|D06 · Q09|真实 xls、xlsx 与失败恢复|
|I36|`GET /api/admin/poets/{id}`|查询诗人详情 · `getById_1`|未见直接调用|D03 · Q08|诗人、头像与人物关系联动|
|I37|`PUT /api/admin/poets/{id}`|更新诗人 · `update_1`|PoetList.vue:107|D03 · Q08|诗人、头像与人物关系联动|
|I38|`DELETE /api/admin/poets/{id}`|删除诗人 · `delete_1`|PoetList.vue:125|D02 · Q08|先算级联或解绑影响，写时再核对|
|I39|`POST /api/admin/poets/{id}/avatar`|上传/修改诗人图片 · `uploadAvatar`|未见直接调用|D06 · Q09|核对旧头像和统一上传的使用者|
|I40|`GET /api/admin/source-documents`|分页查询来源文献 · `listSources`|ContentGovernance.vue:234、ContentGovernance.vue:251、建课脚本|C05 · Q04|服务端检索，回显当前书目或已绑定来源|
|I41|`POST /api/admin/source-documents`|创建来源文献 · `createSource`|ContentGovernance.vue:320、建课脚本|C05 · Q18|兼容 201 和业务 code 200|
|I42|`PUT /api/admin/source-documents/{id}`|编辑来源文献 · `updateSource`|ContentGovernance.vue:319|C05 · Q06|共用书目的影响预览与重新核对|
|I43|`POST /api/admin/source-links`|关联实体与来源文献 · `linkSource`|ContentGovernance.vue:338、建课脚本|C05 · Q06|201 后重读版本，避免重复绑定|
|I44|`GET /api/admin/source-links/{entityType}/{entityId}`|查询实体的来源关联 · `listLinks`|ContentGovernance.vue:294、建课脚本|C05 · Q04|服务端检索，回显当前书目或已绑定来源|
|I45|`GET /api/admin/spots`|分页查询景点列表 · `list`|PoemList.vue:135、SpotList.vue:94|D04 · Q08|城市、图像、视频和关联变化|
|I46|`POST /api/admin/spots`|创建景点 · `create`|SpotList.vue:124|D04 · Q08|城市、图像、视频和关联变化|
|I47|`POST /api/admin/spots/import`|批量导入景点 · `importExcel`|SpotList.vue:148|D06 · Q09|真实 xls、xlsx 与失败恢复|
|I48|`GET /api/admin/spots/{id}`|查询景点详情 · `getById`|未见直接调用|D04 · Q08|城市、图像、视频和关联变化|
|I49|`PUT /api/admin/spots/{id}`|更新景点 · `update`|SpotList.vue:123|D04 · Q08|城市、图像、视频和关联变化|
|I50|`DELETE /api/admin/spots/{id}`|删除景点 · `delete`|SpotList.vue:139|D02 · Q08|先算级联或解绑影响，写时再核对|
|I51|`POST /api/admin/upload`|上传文件 · `upload`|MultiImageUpload.vue:67、VideoUpload.vue:87|D06 · Q09|文件策略、存储失败、媒体格式回显|
|I52|`GET /api/admin/users`|分页查询用户列表 · `list_11`|UserList.vue:90、发布脚本探测|D07 · Q10|账户状态与权限核对|
|I53|`PUT /api/admin/users/{id}/approve`|批准注册 · `approve`|UserList.vue:108|D07 · Q10|账户状态与权限核对|
|I54|`PUT /api/admin/users/{id}/disable`|禁用用户 · `disable`|UserList.vue:122|D07 · Q10|账户状态与权限核对|
|I55|`PUT /api/admin/users/{id}/enable`|启用用户 · `enable`|UserList.vue:129|D07 · Q10|账户状态与权限核对|
|I56|`PUT /api/admin/users/{id}/reject`|拒绝注册 · `reject`|UserList.vue:115|D07 · Q10|账户状态与权限核对|
|I57|`PUT /api/admin/users/{id}/reset-password`|重置密码 · `resetPassword`|UserList.vue:146|D07 · Q10|账户状态与权限核对|

## 认证 · 3 项

|序号|方法与路径|用途及当前 operationId|调用线索|主工作包与验收|兼容或调整|
|---|---|---|---|---|---|
|I58|`PUT /api/auth/change-password`|修改密码 · `changePassword`|管理 Vue 未直调，核对个人改密入口|D07 · Q10|账户状态与权限核对|
|I59|`POST /api/auth/login`|用户登录 · `login`|Login.vue:105、建课脚本|D07 · Q10|账户状态与权限核对|
|I60|`POST /api/auth/register`|用户注册 · `register`|Login.vue:129|D07 · Q10|账户状态与权限核对|

## 公开 · 25 项

|序号|方法与路径|用途及当前 operationId|调用线索|主工作包与验收|兼容或调整|
|---|---|---|---|---|---|
|I61|`POST /api/public/ai-poem/generate`|生成AI诗歌 · `generate`|PoemComposer.vue，query 参数|E05 · Q14|创作身份、模型调用与成本|
|I62|`GET /api/public/ai-poem/{id}`|获取AI诗歌详情 · `getById_9`|静态未定位，保留并核对外部分享|E05 · Q14|创作身份、模型调用与成本|
|I63|`GET /api/public/ai/status`|查询AI生成配置状态 · `status_1`|AiChatBox.vue、ReadingWorkspace.vue|E05 · Q14|状态、流式输出与匿名反馈|
|I64|`POST /api/public/chat`|AI小文对话 · `chat`|AiChatBox.vue · SSE|E05 · Q14|状态、流式输出与匿名反馈|
|I65|`POST /api/public/chat/feedback`|提交AI回复反馈 · `feedback_1`|AiChatBox.vue|E05 · Q14|状态、流式输出与匿名反馈|
|I66|`GET /api/public/cultural`|分页查询文化条目 · `list_10`|CityCulture.vue、CultureCollection.vue|F03 · Q16|文化双状态和缓存撤下|
|I67|`GET /api/public/cultural/categories`|文化类别元信息 · `categories`|CulturalGallery.vue、大屏|F05 · Q17|按地区聚合，不能伪装为按朝代统计|
|I68|`GET /api/public/cultural/{id}`|查询文化条目详情 · `getById_8`|CulturalDetail.vue|F03 · Q16|文化双状态和缓存撤下|
|I69|`GET /api/public/deployment`|查询部署信息 · `version`|scripts/release.mjs 的部署标记|B05 · Q20|核对版本和部署目标|
|I70|`GET /api/public/dynasties`|获取所有朝代 · `list_9`|大屏 getDynasties，可复用已发布选项|F05 · Q17|核对大屏朝代与事件范围|
|I71|`GET /api/public/events`|获取所有历史事件 · `list_8`|大屏 getEvents|F05 · Q17|核对大屏朝代与事件范围|
|I72|`GET /api/public/learning-tasks/{taskCode}`|读取已发布学习任务 · `get_1`|learningTaskApi.js|E03 · Q12|保留分享与匿名提交隔离|
|I73|`POST /api/public/learning-tasks/{taskCode}/feedback`|获取反思步骤 AI 反馈 · `feedback`|ReflectionStep.vue · SSE|E05 · Q14|仅限本题的证据与流式反馈|
|I74|`POST /api/public/learning-tasks/{taskCode}/submissions`|保存学习成果草稿或提交成果 · `save`|LearningTaskView.vue、learningTaskApi.js|E03 · Q12|保留分享与匿名提交隔离|
|I75|`GET /api/public/poems`|分页搜索诗词列表 · `search`|PoemList.vue、CityCulture.vue、大屏、发布预检|F01 · Q15|检索结果区分景点和籍贯关联|
|I76|`POST /api/public/poems/compare`|两篇诗词对照阅读 · `compare`|ReadingWorkspace.vue · SSE|E05 · Q14|状态、流式输出与匿名反馈|
|I77|`GET /api/public/poems/{id}`|查询诗词详情 · `getById_7`|PoemDetail.vue、ReadingWorkspace.vue|F03 · Q16|原诗可见性和来源撤下|
|I78|`GET /api/public/poems/{id}/analysis`|获取诗词AI赏析 · `getAnalysis`|PoemAnalysis.vue，可能触发模型|E04 · Q13|付费风险，禁自动预取和盲重试|
|I79|`GET /api/public/poet-relations`|查询诗人关系图谱 · `graph`|PoetList.vue 图谱|F04 · Q15|图谱仅返回合规的关系和人物|
|I80|`GET /api/public/poets`|分页查询诗人列表 · `list_7`|PoetList.vue、CityCulture.vue、大屏|F05 · Q17|分页、多页累加和可见性|
|I81|`GET /api/public/poets/{id}`|查询诗人详情 · `getById_6`|PoetDetail.vue|F03 · Q16|资料、相关推荐、来源和缓存同查|
|I82|`GET /api/public/spots`|分页查询景点列表 · `list_6`|RegionSpots.vue、RiverSandbox.vue、大屏|F05 · Q17|分页、多页累加和可见性|
|I83|`GET /api/public/spots/regions`|获取区域列表 · `regions`|RiverSandbox.vue、大屏 getRegions|F01 · Q15|全端同序，地区计数可核实|
|I84|`GET /api/public/spots/{id}`|查询景点详情 · `getById_5`|SpotDetail.vue、ReadingWorkspace.vue|F03 · Q16|资料、相关推荐、来源和缓存同查|
|I85|`GET /api/public/timeline`|获取历史时间线 · `getTimeline`|Timeline.vue、管理端事件和诗词及诗人表单|C05 · Q04|公开时间线保留，管理表单换轻量选项|

## 变更登记办法

- [ ] 对每个工作包跑一次方法与路径差集。记录新增、保持兼容、并行过渡、拟弃用四个集合，附真实响应样本和使用者。
- [ ] 新增接口必须登记 operationId、权限、媒体类型、成功和失败码、错误模型、重试语义和回切方式。字段变更单独检查，不用路径相同证明兼容。
- [ ] 逐项核实客户端、脚本、文档和运行记录的迁移。没有替代路径和消费方证据的操作继续保留。新旧共存期限以完整业务周期和已签收的迁移证明决定。
