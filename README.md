# FreeMedi-Agent

面向模拟医院的双端就诊服务。患者用自然语言描述不适，由 Agent 完成选科、查号与预约；就诊前可以查看带院内资料来源的答复。管理端负责医院启用、科室与排班、预约处理、知识发布，以及 Agent 工具调用的追溯。

核心约束：**模型只能读，不能写**。预约写入不注册为模型工具，必须经过独立的确认命令与事务校验。

技术栈：Java 17 · Spring Boot 3.4 · LangChain4j · DeepSeek · MySQL · Qdrant · Flyway · SSE ｜ Vue 3 + TypeScript

## 演示

从一句话到一张确认单，全部来自真实接口与真实模型回复。

![智能导诊：自然语言描述症状，Agent 给出就诊方向、查号、选号并生成确认单](assets/readme/demo-guide-flow.gif)

## 一次就诊怎么走

患者说「咳嗽一周了，上午方便就诊」。Agent 把这句话拆成科室、日期、时段三个条件，先给就诊方向再查号，三个号源都来自当前可约的真实排班。

![Agent 给出呼吸内科的就诊方向，并把补充条件整理进右侧需求栏](assets/readme/patient-guide.png)

选中候选后生成确认单，标出科室、医生、就诊时段与线上取消截止时间。确认之前不占号，确认之后由后端在事务内校验、占号并留审计。

![三个符合上午条件的号源，均标注医生、科室与时段](assets/readme/patient-slots.png)

![预约确认单：2026-12-15 09:00-09:30，呼吸内科陈医生，14 日 23:00 前可线上取消](assets/readme/patient-confirm.png)

## 资料来源可溯源

就诊准备阶段问「这次去要带什么」，答复来自院内已发布的资料，正文下方展开「资料来源」，标明是哪份文档的哪个片段。资料只作为回答依据，不能触发预约写入，也不能越过号源查询与权限检查。

![就诊准备的答复附「资料来源 1 段 · 门诊就诊须知 · 证件与凭证」](assets/readme/patient-visit-sources.png)

## Agent 运行时

一条消息进入后走「模型决策 → 执行 → 落检查点 → 再决策」的循环。模型每轮只能返回四类结构化动作：问询、调用只读工具、给出预约方案、结束。只有只读工具成功才继续下一轮，其余动作都有明确出口；单轮上限 8 步，耗尽即置失败，不静默成功。

管理端可按任务回看每一轮的模型判断、工具调用与耗时，用来核对一次答复究竟读了什么。

![Agent 执行时间线：第 1 轮先检索院内资料 searchHospitalKnowledge，175 ms 返回 1 条结果，再保存回复](assets/readme/admin-agent-timeline.png)

执行边界：

- **模型不可写**。只读工具为查号、预约规则、院内知识；`createAppointment` 不向模型注册。
- **确认不可绕过**。确认请求绑定任务、方案、方案版本与幂等键，方案过期、版本变更或号源失效一律拒绝。
- **不确定可恢复**。提交结果不明时停在执行中并按原方案核验，不换号源冒充原方案成功。
- **入口不可绕过**。预约写入与普通挂号共用同一事务入口，行锁占号并留审计。

## RAG：索引不存正文

正文、版本与发布状态留在 MySQL，Qdrant 只存片段编号与向量。检索时先向量召回，再回表校验当前生效版本与可见范围；索引里没有正文，所以整个集合可以随时删除重建。

![向量化与检索：本地 bge-small-zh-v1.5-q，512 维，Qdrant 可连接，集合内 29 条向量记录](assets/readme/admin-knowledge-index.png)

四条不变量：

1. 索引不存正文，只存编号与向量。
2. 一个嵌入模型对应一个集合，换模型即重建。
3. 只有写入路径可以创建集合，避免并发建集合的竞态。
4. 每个检索 filter 必含发布状态，旧版本与下架资料不参与召回。

## 管理端

工作台把当天要处理的事集中在一屏：停诊待办、知识库待处理、今日门诊、AI 调用失败。

![管理端工作台：停诊待办、知识库待处理、今日门诊与 AI 调用失败四组指标](assets/readme/admin-dashboard.png)

模块：科室与医生目录、排班与号源、预约明细、今日分诊、就诊结果复核、AI 模型配置、Prompt 模板、医学知识库、知识文档与片段、向量化与检索、工具注册表、工具调用日志、就诊运营看板、Agent 执行时间线、AI 调用观测、岗位与患者账号、业务启用。

## 本地启动

需要 MySQL 8、JDK 17、Maven、Node 与 pnpm；语义检索还需要 Qdrant。

1. **数据库与向量库**。准备一个 MySQL 库，按 `docker-compose.yml` 启动 Qdrant（默认 6333）。首次使用需要创建外部卷 `mediflow-qdrant-data`。
2. **后端**。打包后带 `mysql` profile 启动，Flyway 自动执行 V1–V18 迁移。

   ```powershell
   mvn -q -DskipTests package
   $env:MEDIFLOW_DB_USERNAME = 'root'
   $env:MEDIFLOW_DB_PASSWORD = '<你的密码>'
   $env:MEDIFLOW_FLYWAY_ENABLED = 'true'
   java -jar target/mediflow-agent-0.1.0-SNAPSHOT.jar --spring.profiles.active=mysql
   ```

   不配置 `DEEPSEEK_API_KEY` 时使用确定性演示决策，界面流程仍可走通；配置后为真实模型回复。
3. **前端**。`web` 目录下安装依赖并启动，`/api` 代理到 8080。

   ```powershell
   cd web
   pnpm install --frozen-lockfile
   pnpm exec vite --host 127.0.0.1 --strictPort
   ```

4. **号源**。演示窗口过期后重新播种，已有记录不会被覆盖。

   ```powershell
   ./scripts/seed-demo-slots.ps1 -Port 3306 -Database mediflow -User root -Password '<你的密码>' -Days 14
   ```

完整命令与首次启用见 [Windows 本地启动](docs/product/s6-local-acceptance.md#windows-本地启动)。空库首次使用时按 [医院首次启用指南](docs/product/hospital-first-activation.md)配置 `MEDIFLOW_SETUP_REQUIRED=true`，由超级管理员完成医院初始化，按科室 → 医生 → 排班录入数据，再检查并开放预约。

## 演示账号

| 角色 | 账号 | 密码 |
| --- | --- | --- |
| 演示患者 | `demo-patient` | `Mediflow-Demo-A!2026` |
| 演示患者乙 | `demo-patient-b` | `Mediflow-Demo-B!2026` |

管理员账号由部署时初始化，或通过 `MEDIFLOW_ADMIN_USERNAME` / `MEDIFLOW_ADMIN_PASSWORD` 创建；仓库不保存管理员凭据。医院、医生、号源与预约均为合成数据，导诊只提供就诊方向，不提供诊断、处方或用药建议。

## 验收与交付范围

2026-12-01 在 `f48bcf9` 的干净副本验收：45 项浏览器测试与 204 项后端测试通过，独立环境走通首次启用、真实 DeepSeek 查号与确认、停诊通知与重新挂号、Qdrant 索引与患者引用。已知问题与重试方式见[最终验收](docs/product/s6-local-acceptance.md#2026-12-01-最终验收)。

首版已交付：患者自助注册与登录、智能导诊、候选号源与确认单、停诊与重新挂号、就诊准备与资料来源、管理端目录与排班、知识发布与索引、工具调用追溯。

后置范围：Redis 租约与限流、多实例事件分发、JWT 登录流程。当前为模块化单体，没有引入微服务、消息队列与 Elasticsearch。

## 文档

| 文档 | 内容 |
| --- | --- |
| [项目文档索引](docs/README.md) | 架构、数据与产品文档的入口 |
| [Agent Runtime 架构](docs/architecture/agent-runtime-v1.md) | 决策循环、状态机、执行限制与验证边界 |
| [技术栈与选型](docs/architecture/tech-stack-v1.md) | 每项依赖的实际用途与不采用的方案 |
| [持久化设计](docs/architecture/persistence-v1.md) | 任务、方案、工具记录与检查点 |
| [首版路线图](docs/product/delivery-roadmap-v1.md) | 已交付能力与后置范围 |
| [本地验收](docs/product/s6-local-acceptance.md) | 最后一轮验收记录与复演步骤 |
| [求职演示流程](docs/product/s6-local-acceptance.md#求职演示流程) | 按业务顺序串起两端的讲解步骤 |
