# SJG 齐鲁文化数字人文平台

项目围绕黄河流域山东段的诗人、诗词、景观和地方文化，提供内容管理、来源核对、审核发布、公众阅读、研学任务、AI 辅助阅读和数据大屏。

**[系统重构文档与进度](docs/refactoring/README.md)** 集中说明本轮数据保护、后台操作修复和后续计划。需要核对具体结果时，查看[首批验收记录](docs/refactoring/09-verification.md)。

## 项目入口

|工程|职责|本地端口|
|---|---|---|
|[backend](backend/)|Spring Boot、MyBatis-Plus、MySQL，负责业务规则和访问控制|8080|
|[admin-frontend](admin-frontend/)|Vue 3、Element Plus，负责编辑、来源、审核、研学和账户管理|5173|
|[display-v2](display-v2/)|Vue 3，面向公众展示已发布内容|5175|
|[sjg-datav](sjg-datav/)|React、TypeScript、ECharts，展示分区域统计|5180|
|[shared](shared/)|三端共用的响应处理和媒体字段解析|随各前端构建|

## 开发与验证

先读[开发与交付](docs/development.md)和[本地数据库搭建](docs/local_db_setup.md)。使用 Java 17 和 Node.js 24，在独立的本地库中配置数据库连接、`SPRING_DATASOURCE_PASSWORD` 和 `JWT_SECRET`。密钥、个人配置、数据库副本及构建结果留在本地。

后端在 `backend/` 运行 `./mvnw spring-boot:run`。三个前端分别在自己的目录运行 `npm ci` 和 `npm run dev`。根目录的 npm 脚本负责仓库级质量检查。

```bash
# 在仓库根目录执行完整验证，会重新安装根目录和三个前端的依赖
npm run verify:all
```

完整验证需要 Docker、OSV-Scanner、浏览器和可用的依赖审计网络。测试使用临时 MySQL 容器。发布前还需按照[安全运行说明](docs/security-operations.md)和[发布检查清单](docs/refactoring/06-verification-release.md)确认目标服务、数据库和恢复方案。

## 管理员须知

编辑已发布内容后，条目会暂时退出公开展示，需在审核台核对来源、通过审核并发布。旧版后端存在保存文化条目时丢失详情的风险。部署时先核对后端版本，再开放相关编辑功能。切换版本不会自动找回历史缺失数据。
