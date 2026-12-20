# 05　沿黄九城、公开阅读与数据大屏计划

**目标**　让访客沿九城找到景观、诗文、地方风物和一城一课，并理解统计依据。

**方案**　先统一顺序与归属语义，再做两城验证，最后扩展九城。保留水墨视觉、旧地址、场景资产和大屏独立工程。

**技术栈**　Vue 3、React 19、SWR、ECharts、G6、Three.js、GSAP、Playwright

---

[目录与进度](README.md) · [重构总计划](00-plan.md) · [工作包与依赖](08-worklist.md) · [接口台账](07-api-register.md)

## 范围与文件

本章主线为 F01、F03、F05。只核对公开接口、缓存撤下与统计。**F02 和 F04 是独立产品设想，本轮不改首页、城市导航或三维体验，也不将它们设置为上线前置。** `D/` 指 `display-v2/src/`，`V/` 指 `sjg-datav/src/`，`J/` 指 `backend/src/main/java/com/sjg/`。

|工作|既有文件|新增验证|
|---|---|---|
|九城与归属|`J/controller/pub/PublicSpotController.java`、`J/service/PoemService.java`、`D/config/{nineCities,cityAliases}.js`、`shared/index.js`、`shared/index.d.ts`、管理端城市选项|`scripts/city-contract.test.mjs`、`backend/src/test/java/com/sjg/integration/CityAttributionIT.java`|
|导航与城市|`D/config/{siteNavigation,atlasPreview}.js`、`D/router/index.js`、`D/components/layout/SiteHeader.vue`、`D/views/{MapView,RegionSpots,CityCulture}.vue`|新增 `D/components/city/CitySections.vue`、`display-v2/tests/cityJourney.test.js`|
|公开阅读|`D/api/{index,cache}.js`、`D/components/SourceList.vue`、`D/views/{PoemDetail,PoetDetail,SpotDetail,CulturalDetail}.vue`、`D/utils/source.js`|`display-v2/tests/publishedCache.test.js`、`scripts/refactor-e2e.mjs`|
|图谱与工坊|`D/App.vue`、`D/views/{RiverSandbox,PoetList,CraftWorkshop}.vue`、`D/composables/{useThreeSandbox,useImage}.js`、`D/themes/manifest.js`、`display-v2/vite.config.js`|复用 `display-v2/tests/craftWorkshop*.test.js`，另跑实际浏览器和设备检查|
|数据大屏|`V/api/index.ts`、`V/hooks/useDashboardData.ts`、`V/components/AutoFit.tsx`、`V/hooks/useAutoFit.ts`、`V/pages/DataV/panel/{LeftPanel,RightPanel}.tsx`|建议将纯函数抽到 `V/hooks/buildView.ts`，新增 `sjg-datav/tests/buildView.test.ts`，接入独立测试命令|

## F01　先把“属于哪座城”说清楚

建议把九城次序作为编辑约定，统一为 **菏泽 → 济宁 → 泰安 → 聊城 → 济南 → 德州 → 淄博 → 滨州 → 东营**。它是浏览顺序，不能用来推出古人行程、遗产分布或创作地点。公共区域接口返回 `name,spotCount`。沿用 `/api/public/spots/regions` 为线上顺序来源，三端通过共享包读取同一份离线顺序。后端与共享包用契约样本对齐，地区接口失败只能退回顺序，不能伪造计数。

|条件|面向访客的标签|计数规则|
|---|---|---|
|诗词显式关联已公开景点|关联景点 · 泰山|计入该城市“关联景点诗词”。仅凭关联不能宣称写于此处|
|没有景点，作者籍贯命中|作者籍贯关联|沿用公开检索的补充发现逻辑，单独标明。不能计入景点关联数|
|有景点但景点已隐藏或缺失|暂不展示受限地点|不能用作者籍贯偷偷替代，也不能泄露未发布地点名|
|仅主题相近|相关阅读|首期不做无证据的自动归城，需明确依据才可定类|
|文化条目无地区|全域内容|计入全局，不平摊到九城|
|事件没有可靠城市字段|全域历史事件|按实际朝代口径展示，不让城市筛选造成“本城事件”的误解|

- [ ] 在隔离库建五首合成诗。甲有泰安景点且作者来自济南，乙无景点且作者来自泰安，丙关联济南且作者来自泰安，丁无任何归属，戊关联泰安但未发布。除戊外均已公开，相关作者与景点均已发布。逐 ID 核对。
- [ ] 预期全域 4 首，泰安发现 2 首（甲、乙），泰安关联景点 1 首（甲），济南关联景点 1 首（丙）。按 `spotId` 优先，丙不能因为作者籍贯再计入泰安。另加未公开景点和隐藏作者，验证接口不会显示受限摘要。后台草稿数与公开数分开标注。
- [ ] 优先在公开诗词 DTO 兼容增加 `regionBasis` 与 `regionName`，建议枚举 `spot,author_birthplace,unassigned`。证据不够时显示未知。过滤、联想和统计使用同一后端算法，避免前端各自字符串推断。管理端录入使用规范城市名，历史别名只读兼容，批量改库另行审阅。

## F02　可选的两城试走

拟将首层导航收拢为“沿黄九城、诗文名士、地方风物”，保留找诗与导览入口。研学、创作、对读、时间线与三维沙盘均保留可发现入口。首屏可以从菏泽开始，也可以选任意城市，取消把泰安作为唯一默认目的地的写死逻辑。

### 访客体验用例

1. 游客从首页选择泰安，在景观内进入泰山。由互有依据的景点关联进入《望岳》，读原文、注解、出处和 AI 身份提示。点“返回泰安”回到同一区块。
2. 进入下一城聊城，切换到工艺。若已发布条目与现有东昌葫芦工坊的对应关系已核实，进入工坊，退出时返回该条目并恢复原位置。继续至济南。
3. 另一名访客从旧链接直接打开城市文化页，可切回同城景观，选择一条公开材料进入探究任务。无有效内容时显示真实空态、选城和返回。上述路线是验收样本，真实关联必须逐条核验。

|旧地址|处理|测试重点|
|---|---|---|
|`/`、`/map`、`/river-sandbox`|继续以轻量首页为入口，沙盘独立懒加载|首页正常阅读不强制启动 WebGL|
|`/regions/:region`、`/cities/:region`|城市统一主路径建议 `/regions/:region`。旧城市文化地址映射到同城地方风物区，保留合法查询和锚点|中文编码、别名、浏览器返回、刷新、非法城市、分享链接|
|`/poets`、`/poets/all`、`/poets/:id`、`/poems`、`/poems/:id`、`/spots/:id`、`/timeline`|保留列表、详情和旧查询语义，`/poets/all` 继续映射 `view=all`|原筛选、翻页、列表与图谱视图、来源定位|
|`/culture`、`/festivals`、`/crafts`、`/literature`、`/food-opera` 及四种分类详情|保留分类和共享 `CulturalDetail.vue`。`/crafts/workshop` 在 `/crafts/:id` 前|类别对错、工坊返回和无数据退路|
|`/reading`、`/compose`、`/learn`、`/learn/:taskCode`|保留直接访问与情境入口，分享码不变|从阅读启动对读、任务返回、模型不可用仍能阅读|

- [ ] 所有站内链接沿用 `atlasLink`、`isAtlasPreview`、`safeReturnPath`。保留合法 `returnTo`、`preview=inkwash` 与页面锚点，不接受外站返回地址。明确“设计预览 · 样本内容”，线上请求失败不得显示预览样本。
- [ ] 以现有页面验证选城、读文、核对来源、回原处、进入下一城。检查路由参数、返回位置和公开状态。两城通过才扩展其他城市。

## F03　公开缓存和失效

现有 `api.get` 返回解包后的结果，`api.swrGet` 返回 `{data,isStale}`，`prefetch` 只负责预取。现有缓存即使过期也可能先给旧值，刷新失败时继续保留。后台和展示站是不同站点，清一次管理端内存无法解决公开端缓存问题。

- [ ] 先列出每种页面的缓存、后台刷新、前进后退缓存、网络代理和大屏 SWR。公开详情、引用摘录、学习材料、证据等敏感内容首期以实时资格校验为准。页面重新进入、恢复焦点、版本变化时重新验证，未确认前不回显失效正文。
- [ ] 对 404、403 和撤下通知主动清理实体、相关列表、推荐、来源及预取键。检查在途请求使用请求世代或版本比对，失效前发起的慢请求不能写回旧值。断网显示“暂时无法确认公开状态”，禁止把缓存旧文冒充已审核现状。
- [ ] 在需要强制撤回的路径核对响应的缓存策略与代理，避免公共 CDN 或浏览器长期保存可撤下的内容。首期可对受治理详情采用禁用缓存并重新读取，测量代价后再优化。仅对确定无副作用的白名单 GET 预取。
- [ ] 实验 A 同一浏览器打开详情，B 管理端修改，A 刷新、返回、恢复焦点及重新搜索，另开 C 无缓存窗口。三者均以公开查询为准。再次发布后可恢复。额外注入“旧请求最后返回、断网、重新登录、标签页休眠”。
- [ ] 明确边界。已渲染的离线页面或用户已下载的文本无法远程抹除。此批承诺重新进入和重新验证后不再展示失效正文。若业务要求停留页实时撤回，需另定传播时限和推送机制，不能用 60 秒 TTL 当作保证。

## F04　可选的九城与可视化改版

- [ ] 每城建立小表，列出公开景点、诗文、人物、文化、来源、学习任务的真实数量、缺口与可进入的下一步。缺资料可留空，禁止为凑齐卡片杜撰作品与地名对应关系。
- [ ] 水墨主题、`*AnimeUrl` 优先顺序、`resolveFirstImage`、本地图像白名单、OSS 路径及印章占位保留。新增清单核对 `public/images`、主题素材和图册插图。城市视频欠缺时使用已核对静帧，不承诺缺失素材已经上线。资源来源及可用范围记录在内容台账。
- [ ] 保留 App.vue 路由过渡补救逻辑，不加 `mode="out-in"`。测详情返回、连续切城、进入退出工坊与沙盘后 Canvas、定时器和事件监听是否释放。ECharts、G6、Three.js 仍按需分包。加载失败提供文本或静态图退路，重要内容不依赖鼠标悬停。
- [ ] 执行 `npm run test:unit`、`npm run test:coverage`、`npm run build:display`。用真实接口复核撤下传播、历史深链接和前后端统计口径。

## F05　大屏和数字对账

- [ ] 固化 `buildView` 的纯函数样例。保留现状中“分城诗词按景点、诗人按关联作品、事件不按城市、文化分类按地区单独请求”的区别。界面明示过滤条件和分母，不强求不同口径的两个数字相等。
- [ ] 城市、朝代、两者组合、清空筛选各跑一次。文化分类接口没有朝代参数时标出不随朝代变化。任何查询参数扩展先签订契约。快速切换城市时旧响应不得覆盖新城数据。
- [ ] 分页测试 0、1、正好一页、多一条、连续多页、同 ID 重复、总数漂移、50 页上限、尚未达到 total 却出现空页。遇上限或不完整数据明确提示“统计未完整加载”，不能把截断结果绘制成精确总量。只有真实零条才显示 0，服务失败提供重试。
- [ ] 按 1920×1080 舞台验证 1920×1080、1699×828、1366×768 和嵌入窄容器。外层容器等比缩放、居中、允许留边，不裁切。保持管理站和大屏当前受众边界，公开站链接要说明访问条件。
- [ ] 执行拟新增 `npm --prefix sjg-datav run test:unit`、`npm run build:datav`、`node --test scripts/city-contract.test.mjs`。按合成主键明细对账后，再用经授权的当前环境只读样本对账。保留截图、口径、抓取时刻和差异解释，禁止拿历史数量当今天的断言。
### 本章交付检查

- [ ] 在 `backend/` 执行 `./mvnw -B -Pintegration -Dit.test=CityAttributionIT verify`。按 F01 的五首合成诗核对归属 ID，另验隐藏景点不会泄露。
- [ ] 在仓库根执行 `node --test display-v2/tests/cityJourney.test.js display-v2/tests/publishedCache.test.js`。两城返回保留区块，旧响应不能复活已撤下的内容。
