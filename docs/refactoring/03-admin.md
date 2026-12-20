# 03　管理端页面、按钮与开源框架试验计划

**目标**　管理员不抄内部 ID 就能把一首诗从录入一直处理到发布。

**方案**　保留现有路由、鉴权和专用表单，以任务入口和同一条内容的详情组织动作。先测诗词，再复用至其余四类编辑页。

**技术栈**　Vue 3、Vite、Element Plus、axios、渐进式 TypeScript、Node test、Playwright

---

[目录与进度](README.md) · [重构总计划](00-plan.md) · [工作包与依赖](08-worklist.md) · [接口台账](07-api-register.md)

## 文件、导航和职责

本章覆盖 B02、C07、C08、D01–D08。`A/` 代表 `admin-frontend/src/`，`J/` 代表 `backend/src/main/java/com/sjg/`。九个已登录页面全部保留深链接。新工作台在数据可用后再成为默认首页。

|区域与地址|文件|主要动作|收起、限制或补齐|
|---|---|---|---|
|工作台 `/workbench`，新增|新增 `A/views/Workbench.vue`，修改 `A/router/index.js`、`A/views/Layout.vue`|继续上次筛选，进入待审、待发布、缺来源|导入失败有真实批次记录才显示。可重叠指标不能相加为总待办|
|内容库 `/poems`|`A/views/PoemList.vue`，新增 `A/components/poems/PoemEditor.vue`|录入诗词，查看作者、景点、来源与审核|改用真实实体标识，停止手抄 ID。批量生成赏析不自动开放|
|内容库 `/poets`|`A/views/PoetList.vue`|维护人物、年代与头像，查看关联诗词和关系|删除前显示影响，既有水墨头像字段不隐式清空|
|内容库 `/spots`|`A/views/SpotList.vue`|维护城市、位置、图片和视频，查看关联诗词|明确“解除关联”与“删除”的不同后果|
|内容库 `/events`|`A/views/EventList.vue`|维护年代、正文、来源和图像|从轻量朝代选项选择，不为表单读整条时间线|
|内容库 `/cultural`|`A/views/CulturalList.vue`，新增 `A/components/culture/CulturalEditor.vue`|按类别编辑公共项与专属详情，送至审核|移走旧一键发布，原下架需求保留明确去向。无批量导入按钮|
|审核与来源 `/content-governance`|`A/views/ContentGovernance.vue`，新增 `A/components/review/ReviewPanel.vue`、`A/components/review/SourcePicker.vue`|默认审核队列，另有来源库和关联核查|列表获取标题摘要，条目内选来源，关联页可按实体搜索|
|探究任务 `/learning-tasks`|`A/views/LearningTaskList.vue`，新增 `A/components/learning/TaskEditor.vue`|选材、设问、预览、发布、复制链接|复制改名为复制为草稿，JSON 放入高级工具，细则见[第四章](04-learning-ai.md)|
|运行与账户 `/ai-metrics`|`A/views/AiMetrics.vue`|按时间看可用性和反馈，刷新失败可重试|不默认开放用户原始对话、模型密钥或批量生成|
|运行与账户 `/users`|`A/views/UserList.vue`|审批、拒绝、禁用、启用、重置密码|只保留一列操作，移走新增、导入、编辑、删除|
|登录 `/login`|`A/views/Login.vue`、`A/api/index.js`，新增 `A/stores/session.js`|登录、明确账户用途、退出和改密|注册说明写清审核规则。获批为普通用户不具后台权限，不许暗示自动成为管理员|

通用组件仅承接列表、表单壳、文件选择和加载状态。修改 `A/components/{DataTable,FormDialog,ImportDialog,MultiImageUpload,VideoUpload}.vue`，新增 `A/components/common/DeleteImpactDialog.vue`、`A/composables/useListQuery.js`、`A/config/adminNavigation.js`、`A/utils/reviewActions.js`。沿用已有 Pinia 注册，只保存会话展示和必要的选项缓存，路由持有可分享筛选条件，编辑草稿由页面保管。服务端权限是最终依据。

## B02　先消除点了没用的操作

首批已经保留原路由，浏览器实测结果见[第九章](09-verification.md)。上表中的独立工作台、导航改造和专用编辑器仍为后续设计。

- [x] 用户页只出现一列操作，按状态提供批准、拒绝、禁用、启用、重置密码。新增、批量导入、编辑、删除四个空入口已移除。
- [x] `DataTable` 只在接收到相应回调或行操作插槽时显示动作。五个内容列表使用 [deleteContent.js](../../admin-frontend/src/utils/deleteContent.js) 说明具体影响。学习任务独立确认。取消不写入，确认一次提交一次。
- [x] 文化条目列表以“前往审核”替代未审核直发。已发布条目仍可下架。通过审核之后保留正在操作的条目，可以继续发布。
- [x] 列表仅接受最近一次请求的结果。先发请求迟到、失败、切换筛选、删除最后一页和组件被销毁分别处理。
- [x] 五类内容表单无变化时不发送写请求。失败时保留输入。导入结束清空文件，任务操作结果不明时通过刷新核对状态。
- [ ] D02 继续增加按对象计算的删除影响与执行前复查。目前确认框列出影响类型，未统计实时数量。

[管理端回归测试](../../admin-frontend/adminOperations.test.mjs)接入了根目录 `npm run test:admin-contract`。以下补充浏览器操作列断言，使用已登录的隔离管理员与测试应用根地址。

```js
import assert from 'node:assert/strict'
export async function verifyUserTable(page) {
  await page.goto('/users')
  await page.getByRole('columnheader', { name: '用户名' }).first().waitFor()
  for (const name of ['新增', '批量导入', '编辑', '删除']) {
    assert.equal(await page.getByRole('button', { name, exact: true }).count(), 0)
  }
  assert.equal(await page.getByRole('columnheader', { name: '操作', exact: true }).count(), 1)
}
```

## C07　用《望岳》作为第一条完整流程

### 页面草图和状态

```text
内容库  /  诗词  /  望岳                        公开状态  暂不可见
杜甫   唐   关联景点 · 泰山                     当前审核  待审核

正文与注解             来源与定位                审核记录
[当前正文]             [书名、作者、年份]         本次修改及时间
[编辑前后变化]         [页码、定位、摘录]         阻止发布的原因
                      [搜索或新建来源]           [核对并通过]  更多

返回“诗词 · 泰安 · 第 2 页”                     [取消]  [保存并查看审核]
```

显示当前状态、此刻访客能看到什么、下一步动作。浏览模式展示审核动作，编辑模式底栏展示保存动作，两组主按钮不同时争夺焦点。没有可信旧版本快照时，差异区只比较本次打开时的原值和未提交改动，不能声称可追溯重构前的正文。

|数据状态|常显主动作|更多或说明|服务端请求|
|---|---|---|---|
|尚未保存|保存并继续|无实体 ID 前禁用绑定，保存后保留位置|POST poems，读取回执|
|无来源、未发布|补充来源|解释单条发布为何受阻。允许核对不等于允许发布|查书目、建书目、关联，成功重读版本|
|草稿|提交审核|说明将进入待审核|PUT content-reviews，目标 needs_review|
|待审核、有来源|核对并通过|修改、查看来源、查看历史|PUT content-reviews，目标 approved|
|已通过、有有效来源|发布|显示公开范围。仍可退回编辑并重新送审|PUT content-reviews，目标 published|
|已发布|查看公开页|编辑前提醒保存会暂时下线。归档与永久删除分开|GET 公开详情，归档另行确认|
|已发布且来源待补充|补充来源|突出公开标签与 AI 限制，变更前展示是否需要重审|源变更按 C05 校验|
|已归档|查看记录|不推测有“直接恢复发布”的权限|只读详情|
|版本过期、记录不存在、无权|刷新并核对或返回|保留未提交草稿，明确冲突对象。无权不显示危险动作|409 后重读，403 保留会话|

主操作使用 `availableActions` 与服务端返回的 `blockers` 决定，未知动作默认不可执行。用动词命名按钮，“已通过、已发布、已归档”只作标签。列表标题可点，普通行最多一个强调动作和“更多”。审核通过和单条发布保持两个独立动作。

### 操作脚本

- [ ] 在隔离库固定 `《望岳》· row=1 · poemId=41 · reviewId=8`，另建同名不同作者的样本。用浏览器验证标题、作者、城市依据和定位能区分两条。所有流程同时测试从内容库和审核队列进入。
- [ ] 以 `/poems?keyword=望岳&page=2` 等筛选进入编辑。先填足分页数据，另一次测试用单条唯一命中。修订注解时提示“保存后前台暂时不可见，重新发布后恢复”。保存失败保留输入，成功更新回执与当前版本。
- [ ] 来源页输入关键词检索第 107 条书目，支持翻页、新建并选中、输入定位和摘录。新建书目成功而绑定失败时，保留新书目 ID，仅重试绑定。重复提交先查已有关联，不再新建同一书目。
- [ ] 从保存回执直接进入审核详情，URL 可使用 `/content-governance?tab=reviews&reviewId=8&status=needs_review`。审批后列表项离开原筛选，详情保持打开，给出“已通过，尚未公开”和“发布”。关闭时回原筛选、页码和焦点，最后一页被清空则退回上一页。
- [ ] 同一原诗做四次不走缓存的公开查询。已发布、已编辑、已通过、已发布的目标记录命中数为 `1 → 0 → 0 → 1`。同时检查公开详情、审核表和来源。数字按实体 41 核对，避免同名记录影响。另测已打开浏览器回退与大屏刷新，见第五章。
- [ ] 再走新建路线。新增即拿到 ID，绑定来源、核对、通过、发布，全程 0 次手抄实体 ID，0 次靠切筛选找回审批结果。键盘、鼠标和 390 像素宽屏均可完成单条操作。

## C08　批量审核保留逐条结果

- [ ] 只允许当页、可处理且已获取最新版本的行参加。跨页清空选择并解释。显示勾选数、缺来源数、已变更数和实际动作“通过并发布”。上限 100，未选不出现批量工具栏。
- [ ] 默认 `allowUnreferenced=false`。单条缺来源时禁止发布。批量例外独立确认，逐条展示缺口和“来源待补充”标记，关闭后重置授权选择。操作人不能靠勾选绕过 admin 校验。
- [ ] 混合测试包括有依据的诗词、缺来源的节庆、已过期版本、重复审核 ID 和模拟数据库失败。按请求条目核对成功、失败和原因，成功项提交，失败项无半成品。结果可键盘访问，切页后重试只选重新核对过的失败项。
- [ ] 重复提交、超时、刷新时读取实际状态再重试。一次失败不能让已成功条目再次发布。`admin-frontend/batchReview.test.mjs` 和 `backend/src/test/java/com/sjg/service/BatchContentReviewServiceTest.java` 保留既有分项契约。

## D01　工作台与通用交互

- [ ] 用一份导航配置生成菜单、面包屑和标题，路由守卫继承 admin 限制。迁移前默认 `/poets`，工作台三项真实计数、错误重试和返回测试通过后切到 `/workbench`。旧链接、刷新、历史记录都能打开。
- [ ] 点击待审、已通过、缺来源分别带相同过滤条件进入列表，展示总数与查询时点。无法取数时显示暂不可用及重试。导入失败仅有本次响应时留在导入结果，不能在工作台伪造跨会话统计。
- [ ] 管理端在列表和详情面板之间保留查询条件与当前记录，弹窗关闭恢复焦点，键盘可选择来源、取消和确认。正文、状态及危险操作同时提供文字提示，不能只靠红绿颜色。
- [ ] 明确登录失效、草稿未保存、权限不足、空数据和重试的文案。返回地址限定站内安全路径。未提交的正文、账号和学生答案禁止直接存到 URL 或通用持久缓存。

## D02　永久删除和关联影响

新增 `J/service/DeletionImpactService.java`、`J/controller/admin/DeletionImpactController.java` 与 `backend/src/test/java/com/sjg/integration/DeletionImpactIT.java`。影响摘要包含各类对象数量、少量可辨认标题、动作种类、版本与阻止原因。预览成功后只弹一次确认，写入时锁定并复算，依赖变化则返回 409 重新核对。前端关闭绕不过服务端。

|对象|预览必须列出|决策|
|---|---|---|
|诗人|连带诗词、人物关系、相关赏析、审核与来源关联、研学引用|优先归档，永久删除需要逐项确认影响。任何未能解析的引用阻断|
|诗词|赏析及治理记录、关联来源、研学材料、公开链接|不得删通用书目，保留历史记录。展示引用失效风险|
|景点|解除关联的诗词数量及归属变化，城市与任务引用|明确诗词保留。核对解绑后哪些内容需要重新送审|
|历史事件|时间线、来源和任务引用|列明公开时间线的变化|
|文化条目|实际扩展表、媒体引用、工坊或任务链接|只删本条详情，不能顺手删公共图片、视频和共享来源|
|学习任务|分享码、匿名提交数量和导出可用性|有提交时默认仅下架，永久删除单独走数据保留决策。待确认前不开放带成果的硬删除|
|账户、来源文献|当前业务无需通用删除|不提供通用表格删除入口，来源变更先做影响检查|

- [ ] 在隔离库增加引用，分别测试取消、确认、确认前新增引用、依赖无法解析和数据库异常。取消写请求 0，确认最多 1。影响变化后实际删除为 0。任何孤立关系或误删共享书目均阻断交付。
## D03–D05　各领域不可通用化的部分

- [ ] **诗人**　联调 `J/service/PoetService.java` 和 `J/service/PoetRelationService.java`。检查生卒年、朝代、籍贯、资料完整度和同名辨认。保留 `avatarAnimeUrl` 与 `avatarUrl` 的兼容优先级。验收含无头像、旧多图、关系方向、未发布关系不得出现在图谱。
- [ ] **景点**　联调 `J/service/SpotService.java`。城市来自同一列表，录入坐标校验数值和范围，保留历史媒体顺序。关联诗词用实际 ID，不按同名猜测。解绑后验证公开详情、统计与诗词筛选。修改名称时检查前端按名称维护的文案映射。
- [ ] **历史事件**　联调 `J/service/EventService.java`。年代、朝代和发生地只使用有证据的字段。未知年份不能补成当年或公元 0 年。编辑后检查公开时间线暂隐，重新发布后顺序正确。
- [ ] **文化条目**　联调 `J/service/CulturalItemService.java`。类别仅在新增时选，已存在记录锁定类别。将四类字段放在各自表单，提交时只带当前类别。编辑前读详情而非列表摘要，加载失败不能以空表单覆盖原数据。

|类别|专属字段分组与新增组件，均在 `A/components/culture/`|重点场景|
|---|---|---|
|`festival`|`FestivalFields.vue`，日期、起源、习俗、饮食|旧版空字符串、原值为 NULL、跨节日期|
|`craft`|`CraftFields.vue`，工艺类别、材料、工具、流程、传承人、代表作、难度、学习资源|难度缺省不得覆盖原值，工坊与图文入口均需回归|
|`literature`|`LiteratureFields.vue`，体裁、发源地、人物、情节、意义、相关景点、采录来源|采录说明与规范书目关联同时保留，防止混用|
|`food_opera`|`FoodOperaFields.vue`，子类、菜系、原料、做法、代表菜、历史、现状、保护级别|饮食与戏曲分支切换不能清掉另一组旧值，禁止强行新建第五张详情表|

- [ ] 用独立 `PUT /api/admin/cultural/{id}/detail` 表达新的显式语义，避免旧 DTO 忽略未知指令。提交 `expectedRevision, category, detailAction`。`merge` 仅修改白名单字段，`clearFields` 明确列出要清除且允许为空的列，`replace` 要求匹配类别的完整对象并显示差异。未携带指令就走 S02 兼容公共字段更新。
- [ ] 公共项和详情在一次保存中同时变更时，通过上述新命令可选 `item` 一并提交，后端一次事务、一次版本推进、一次重审。禁止前端拼接两个 PUT 造成半成功。首版不提供删除整段详情快捷键。示例清空请求只影响工艺的工具字段。

```json
{
  "expectedRevision": 9,
  "category": "craft",
  "detailAction": "clearFields",
  "fields": ["tools"]
}
```

## D06　Excel 与媒体

- [x] 诗人、诗词、景点、事件四页提供批量导入。后端用 `WorkbookFactory` 识别两种 Excel 格式，首张表的第一行作表头，纯空行忽略，非空行缺名称、数字无效或需用公式求值时拒绝整批导入。
- [x] 真实 xls 和 xlsx 在四个入口分别验证。无效数据提示行列，数据库故障不回显 SQL 文本，失败后内容与审核同步回滚。
- [ ] 增补模板列名核对、伪扩展名、重复行、文件上限和外键错误的逐项说明。现阶段按固定列位置读取，操作者须自行核对模板与重复项。
- [ ] 导入先展示校验结果、原文件行号、列名、原因和可行修复。旧端保持既有事务语义，优先采用“整批预检，错误先修，确认后同批提交”，避免成功项被重复导入。若要部分成功，单独设计批次与幂等凭证，再开放逐行事务。每个落库实体均进治理。禁止把批量审核的逐条提交策略直接套给导入。
- [ ] 为 `J/controller/admin/UploadController.java`、`J/service/UploadPolicy.java`、`J/service/OssService.java` 做文件类型、大小、路径、失败和权限测试。多图组件传 `string[]`，视频组件传 JSON 字符串，向旧表写 JSON 数组字符串。用 `@sjg/shared` 的 `parseMediaUrls/firstMediaUrl` 保证回显，避免字符串再次编码。
- [ ] 回归 `poets / spots / spots/anime / spots/videos / events` 目录规则、已存在的水墨优先字段、旧 http(s) URL、多图排序、取消上传、保存失败重试和缺 OSS 凭据。先用存储替身，真实上传只在确认的测试前缀执行并记录清理范围。仅登记可能的孤立文件，不自动删除旧资源。

## D07　会话和账号

|账号状态|可见动作|不可误导之处|
|---|---|---|
|pending|批准、拒绝|审批后仍以原角色为准|
|approved|禁用、重置密码|普通用户不能进入管理页，操作前显示目标账号|
|disabled|启用、重置密码|启用不会让旧令牌复活|
|rejected|查看状态|不展示无后端支持的“重新审批”|
|当前管理员|当前账号标记、重置密码|前后端均禁止禁用自己。服务端按主键顺序锁定相关账号，防止管理员同时禁用对方|

- [ ] 现有角色继续使用 `hasAuthority("admin")`。检查 `J/controller/admin/AuthController.java`、`J/service/UserService.java`、`J/config/SecurityConfig.java` 和令牌过滤逻辑。登录、注册、改密、重置、停用、重新启用分别验证。前端按认证状态显示，伪造本地标记不得获得数据。
- [ ] 保留最短 15 字符、BCrypt 72 字节边界、弱口令拦截、原有登录限流与凭证版本失效。登录不强制历史密码当场修改。确认普通账户的实际用途前，只陈述“账号获批不授予后台权限”，提供返回公开站点的清楚入口。
- [ ] `npm run test:admin-contract`、`npm run build:admin`，后端执行 `./mvnw -B -Dtest=AuthServiceSecurityTest,JwtCredentialBindingTest,UploadSecurityTest test`。浏览器再测 401、403、超时、跨标签退出和路由刷新，不能只测本地存储。

## D08　模板试验的决定标准

默认继续用 Vue 3、Element Plus 和现有 npm 工程。只有 C09 后仍有可复现的布局、导航或操作权限问题才启动试验。最多 **1 人日**，结束后直接给出保留或移植决定，主项目不依赖试验结果。

|选项|当前决定|重新评估条件|
|---|---|---|
|现有组件 + 渐进 TS|主方案，保留 API 与登录|同样流程仍出现共性布局问题|
|[Pure Admin 精简版](https://github.com/pure-admin/pure-admin-thin)|首选对照。其 [package.json](https://raw.githubusercontent.com/pure-admin/pure-admin-thin/main/package.json) 限定 pnpm，隔离使用，验证能否只移植布局|相同权限、相同数据、相同路由、同一回归脚本比较。固定上游提交并保留许可证|
|[Vben Admin](https://github.com/vbenjs/vue-vben-admin)|暂缓整套接管|真实出现多角色、动态菜单、复杂表单且现有方案持续增加维护成本|
|[RuoYi-Vue](https://github.com/yangzongzhuan/RuoYi-Vue) / [RuoYi-Vue-Plus](https://github.com/dromara/RuoYi-Vue-Plus)|保留现有认证、审核事务和 Spring Boot 应用|有多校隔离、部门数据权限或统一组织身份的明确业务需求，再评估迁移成本|
|[Strapi 草稿与发布](https://docs.strapi.io/cms/features/draft-and-publish)|只参考版本分离的产品思路|若明确要求“旧版继续可见、新版单独审核”，先评估正文、来源快照、纠错撤下、索引和缓存，再选技术|

- [ ] 记录当前布局完成三项任务的耗时、误点击数、点击数、首屏 JS 体积、受影响文件数和键盘缺陷。任务固定为改一首诗并发布、查找第 107 条来源、从审批后继续发布。两种方案共用同一后端和样本。建议每项各跑 3 次取中位数，注明样本量，不能宣称统计显著。
- [ ] 只在隔离目录试菜单与页面壳，复用 PoemEditor 和 ReviewPanel。若依赖替换鉴权、改变站点权限、重写业务逻辑、强制整库切包管理器或出现回归，直接停止。
- [ ] 建议入选条件为至少修复两个可复现问题，三项任务均无新增错误，至少一项中位耗时改善 15% 或减少两次交互，初始 JS 增量不超过 10%，新增依赖能通过许可与依赖检查。阈值是项目建议，试验前锁定。没有足够改善就继续使用当前布局。输出 `docs/decisions/admin-layout.md` 记录版本、数据、截图和结论。
### 本章交付检查

- [ ] `node --test admin-frontend/actionVisibility.test.mjs admin-frontend/dataTableErrorState.test.mjs admin-frontend/batchReview.test.mjs` 全部通过，九页按钮均有处理器、加载反馈与取消路径。
- [ ] 在 `backend/` 运行 `./mvnw -B -Pintegration -Dit.test=DeletionImpactIT,ContentWritesIT verify`。确认删除影响变化返回冲突，四类详情的 20 组基础动作均有证据。
### D02　删除之前必须统一后端实现

基线中单首删诗会先解除 `poem_event`，删除诗人引起的批量删诗没有对应处理。已在 `PoetService.delete` 补上双向人物关系、诗词事件、赏析及治理清理。真实生产库外键仍待核实。

- [x] 在 [ContentWritesIT](../../backend/src/test/java/com/sjg/integration/ContentWritesIT.java) 覆盖诗人、诗词、双向关系、诗词事件、赏析和共用来源，核对目标与保留对象。研学材料仍引用诗人或关联诗词时拒绝删除。
- [ ] 将单首删除和删除诗人的批量清理收敛到同一个后端方法。先锁定并收集关联主键，包括诗人同时作为关系 A 和 B 两个方向。清除目标诗词的事件关联、赏析依赖与相应审核来源。对 `poet_relation` 单独清理其审核与来源绑定，再删除目标关系、目标诗词和诗人。实际删除次序须通过现库外键校验。
- [x] 按主键对账。另一个诗人、历史事件本体、共用书目和非目标链接保留。目标诗人、目标诗词、关系、赏析不再有当前审核和来源孤儿。
- [ ] 在最后一步注入失败并重新查询，所有对象、链接和当前审核状态均恢复。若某类引用无法判定，D02 只交付预览与阻止原因，禁止提供可绕过的直接删除。
