# FreeMedi-Agent 文档入口

FreeMedi-Agent 是项目显示名称。Java 包 `com.mediflow.agent` 和 Maven 构建产物 `mediflow-agent` 用于代码和本地启动。

> 更新至 2026-12-01。[仓库首页](../README.md)提供双端入口、启动顺序与推荐演示路线。[首版交付计划](product/delivery-roadmap-v1.md)维护已交付、后置范围与 S0—S6 阶段记录。
> S0 日期基线已恢复，S1 患者真实登录、身份隔离与预约正确性基线已验收。见[S1 验收及演示账号](product/s1-patient-session-acceptance.md)。需求与候选见[S2 验收](product/s2-appointment-options.md)，资料问答见[S3 验收](product/s3-knowledge-consultation.md)，预约后咨询见[S4 验收](product/s4-visit-preparation.md)，预约恢复、限时与追踪见[S5 验收](product/s5-booking-recovery.md)。
> [S6 综合验收](product/s6-local-acceptance.md)记录真实 DeepSeek、Qdrant 和 Chrome 的结果，包括医生与科室引用、资料下架以及本地启动步骤。

2026-12-01 已从 `f48bcf9` 完成[最终验收](product/s6-local-acceptance.md#2026-12-01-最终验收)。从零启动可查阅 [Windows 本地启动](product/s6-local-acceptance.md#windows-本地启动)及[医院首次启用指南](product/hospital-first-activation.md)。

## 阅读顺序

1. [首版交付计划](product/delivery-roadmap-v1.md)：四个患者业务页面、七项核心、五类工程支撑、后置范围、A01—A18 验收及 S0—S6 开发顺序；同时标注已有基础和待补内容。
2. [S0 复核与基线记录](product/s0-baseline-2026-11-17.md)：修复前后测试、配置环境、代码遗留与 S1 放行边界；此前静态检查见[产品核查记录](product/project-review-2026-11-17.md)。
3. [Agent 架构](architecture/agent-runtime-v1.md)、[数据模型](database/data-model-v1.md)：理解当前运行机制及业务边界。
4. 要继续某个具体话题时，再阅读对应的技术或设计文档；历史资料统一进入[归档索引](archive/README.md)。

## 活跃文档及职责

| 文档 | 维护什么 | 如何使用 |
|---|---|---|
| [首版交付计划](product/delivery-roadmap-v1.md) | 已确认范围、代码现状、验收标准与 S0—S6 阶段 | 唯一执行总纲；功能批准不代表代码已实现或具体架构已获批准 |
| [S0 复核与基线记录](product/s0-baseline-2026-11-17.md) | 实测基线、日期修复、环境阻碍和 S1 启动依据 | 区分 S0 修复后 122 项与 S1 新增场景后的 128 项，不把未测项计通过 |
| [S1 验收](product/s1-patient-session-acceptance.md) | 登录接口、合成账号、双患者隔离和浏览器预约证据 | 查看本地演示与复验步骤 |
| [S2 验收](product/s2-appointment-options.md) | 共享需求、候选选择、确认和本地验收 | 查看接口、流程与后续验证边界 |
| [S3 首批验收](product/s3-knowledge-consultation.md) | 资料检索、来源、无依据和故障处理 | 核对浏览器验收和本地导入方式 |
| [S4 验收](product/s4-visit-preparation.md) | 预约关联就诊准备、只读约束与身份隔离 | 复验普通挂号和 Agent 两种预约来源 |
| [S5 验收](product/s5-booking-recovery.md) | 预约恢复、模型和工具限时、有限重试、任务追踪 | 复验超时、网络中断、刷新、原单核验与真实 DeepSeek 查号 |
| [S6 验收和本地演示](product/s6-local-acceptance.md) | 真实依赖综合验收、资料维护、Windows 启动、求职演示流程 | 演示前按步骤准备近期号源、资料索引与测试账号 |
| [医院首次启用指南](product/hospital-first-activation.md) | V18 每院独立部署、技术交接、系统初始化、基础数据录入和预约开放 | 新医院从空库启用或复验时按角色执行 |
| [管理端院内资料](product/admin-knowledge-management.md) | 本地管理员登录、工作台、版本与片段查看、下架、草稿索引与发布 | 核对患者引用资格、下架影响和发布结果 |
| [管理端 Agent 工具与模型配置](product/admin-tool-logs.md) | 按任务查看 Agent 追踪，核对工具参数和生效的模型设置 | 复验预约调用链、管理员权限和运行时设置 |
| [前端浏览器回归](../web/e2e/README.md) | 两条预约路径、跨页返回、窄屏和失败恢复 | 修改前端后用模拟接口复验 |
| [产品核查记录](product/project-review-2026-11-17.md) | 日期明确的源码问题、用户约束、整理记录 | 讨论范围的事实依据，不另建排期 |
| [M3 实现与遗留项](product/m3-rag-plan.md) | 知识导入、索引、检索和 Agent 接入现状 | 保留历史 M3 编号，当前实施与验收统一归入主计划 S3 |
| [Agent Runtime](architecture/agent-runtime-v1.md) | 模型、工具、状态、确认与恢复 | 以当前接口与代码路径说明能力和限制 |
| [持久化实现](architecture/persistence-v1.md) | MySQL 检查点、预约事务、迁移、SSE/索引边界 | 不将分离的事务或事件回放误写成完整恢复 |
| [技术栈决策](architecture/tech-stack-v1.md) | 实际依赖、技术选择和计划/验证状态 | 区分源码版本、历史环境和未落地能力 |
| [数据模型](database/data-model-v1.md) | V1—V8 迁移、字段、外键、事务与未使用列 | 以迁移与实际写路径为依据，不以字段存在宣称功能完成 |
| [前端方向](design/frontend-direction-v1.md) | 已确认门户定位、任务操作方向、视觉原则 | 页面职责与功能范围已确认；具体线框与接口需实施前评审 |
| [页面布局与实现对照](design/frontend-layout-v1.md) | 患者页面、登录及旧交互意图的落差 | 核对当前页面及旧设计中待实现的能力 |

## 当前项目基线

- 产品名 **FreeMedi-Agent**，旧 Java 包名与数据库名仍使用 `mediflow`。
- 首页、智能导诊、普通挂号、我的预约已有源码与首版接口；全项目并非只有聊天入口。
- 单 Agent 有动态只读工具循环；预约写入通过独立确认、共用业务服务与核验。任务状态、幂等和事务是已有工程基础，仍有边界与恢复缺口。
- S1 第一批已补预约写时的未来时间、开放排班及医生/科室启用检查，并增加 6 项集成场景；普通挂号页已补筛选清旧选择、查询中禁提交及过期响应丢弃，随后通过浏览器流程验收。
- 智能办理页同时支持表单和对话。需求更新后可比较最多三个真实号源，选中后才显示确认单。预约后可从「我的预约」开启本次就诊的独立只读咨询。
- 就诊准备与预约规则支持可展开的来源，系统分别提示查无依据和 Qdrant 故障。科室、医生资料、版本生命周期与下架场景已有验收证据。
- 已交付患者自助注册、院方开户与密码重置，以及本人任务和预约的隔离。管理端支持资料导入预览、草稿索引与确认发布。命令行导入用于维护受控资料。
- 患者端可取消、改约及查看停诊和安排更新。管理端可进行首次启用、基础数据维护、停诊及就诊处理，也可配置模型和提示词。[首版交付范围](product/delivery-roadmap-v1.md#5-双端交付范围与后置事项)

## 已确认的首版边界

- 核心：需求可调整、真实候选与选择、按查询结果调整行动、可靠预约、有来源资料、咨询与办理衔接、失败后续办；仍以当前实现表判断完成情况，不能把计划写入视为完成。
- 支撑包括患者身份与本人隔离、资料生命周期、任务工具追踪、自动化和真实模型评估，以及干净环境可复现演示。
- 后置事项包括站外通知、候诊叫号、院内系统对接、复杂账号中心、长期记忆、候补、高级检索、多 Agent、Redis 协调与多实例。[后置范围](product/delivery-roadmap-v1.md#52-后置与明确不做)
- 本地求职展示不降低工程严谨性，无公网部署要求。阶段与验收只在主计划维护，不在各设计文档另起排期。

## 归档与其他资料

- **已归档**：最早项目草案、项目计划 v2、M2 实施方案、M2 验收、导诊修复记录，以及早期风格候选图。旧路线与 M3 文档各保留一份整理前快照，详见[归档索引](archive/README.md)。
- 归档内容保留原有日期、验收数字和决策过程，只补历史标识并修复链接；不作为当前需求或完成证明。
- [knowledge/](../knowledge/) 的 6 篇 Markdown 是 RAG 导入输入。S3 已按实际能力更新合成预约说明，使用已有库时需重新导入和索引。
- `.workbuddy/memory/` 的 3 篇本地开发记忆保持原位置，不入 Git；只作辅助线索，包含失效环境信息与敏感配置，不复制到公开文档。
- [旧布局图](design/freemedi-layout-v1.svg)仍为布局附件，不能当作已实现页面；早期风格候选已归档。

## 验证口径与后续

2026-10-16 的历史记录包含隔离 MySQL 8.0.34 套件 122 项通过，另有 16 项真实 Qdrant 测试。2026-11-17 的新复测先发现 1 项日期失败，修复后恢复 122 项全过；S1 新增场景先验证 5 项失败，补写时检查后 **128 项全部通过，0 失败、0 错误、0 跳过，含 51 项 MySQL 集成测试**。两批证据分开保留。此批未执行真实 Qdrant 和模型生成验证。MySQL 8.4 仍无对应版本验证结论。

以后复测可参考 [MySQL 脚本](../scripts/test-mysql.ps1)、[Qdrant 脚本](../scripts/test-qdrant.ps1)，不能把裸 Maven 跳过集成测试算全量通过。测试只写隔离实例；开发库仅只读核对，尚未续期近期号源。演示前应核对日期，必要时使用[续期脚本](../scripts/seed-demo-slots.ps1)。

2026-11-18 跨日复测的 128 项全过。S1 收尾加入登录与隔离验证后，隔离 MySQL 套件 129 项全过，Vue 类型检查和 Vite 构建通过。实际 Chrome 验收包含双患者登录、普通挂号和 Agent 预约。见[S1 验收](product/s1-patient-session-acceptance.md)。

2026-11-20 患者端发布前复验使用 `mvn -o test` 和 `pnpm test:e2e`。后端离线测试实际执行 91 项，全部通过，依赖外部服务的 73 项按条件跳过。前端构建和 10 项模拟浏览器回归均通过。真实依赖的验收记录见 [S6 综合验收](product/s6-local-acceptance.md)，前端复验入口见 [浏览器回归说明](../web/e2e/README.md)。

管理端现有能力与后续边界统一在[首版交付计划](product/delivery-roadmap-v1.md)维护。重大接口、状态或数据库变更先评审影响并确认。只在明确要求时推送远端，文档不记录密钥或本地敏感值。
