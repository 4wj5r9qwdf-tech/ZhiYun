<!--
修改标记：ZY-ERP-20261221-生产计划工作台，双来源工作台办理、分项预览与迁移验证
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试状态：本地隔离验证，未部署
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试状态：本地回归范围和结果见生产计划任务记录
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
文件版本：1.1.2
文件用途：织云可复用测试资产入口
功能目的：从业务场景找到已有测试、复跑方法和清理边界
设计思路：框架测试就近维护，共享用例在根目录按用途存放
实现方法：索引既有入口，登记跨模块场景的依赖、断言和副作用
关键约束：只收录合成数据和可审查的测试源码，运行输出不入库
依赖与引用：Docs/规范/开发规范.md、Docs/项目记录/测试与验收清单.md
初始开发人员：JY
当前责任人：JY
最近修改人员：JY
初始开发时间、最近修改时间、最近测试时间：2026-12-19
修改标记：ZY-ERP-20261219-测试资产
测试人员：JY
测试状态：本地验证见任务交付记录
测试范围与记录位置：Docs/项目记录/测试与验收清单.md
修改标记：ZY-ERP-20261219-协作规范，Flyway 隔离回归与部署边界
最近修改人员、测试人员：JY
最近修改时间、最近测试时间：2026-12-19
AI辅助工具：Codex
修改标记：ZY-ERP-20261219-协作规范，核对人员登记和任务交接
最近修改时间、最近测试时间：2026-12-19
最近修改人员、测试人员：JY
测试状态：Codex 执行文件头及归档静态核对
修改标记：ZY-ERP-20261219-内部资料，明确分级、受控接续与隔离检查
最近修改人员：JY（Codex 辅助）
最近修改时间、最近测试时间：2026-12-19
测试人员：Codex
测试状态：本地核对，远端运行待验证
测试范围与记录位置：tests/README.md
修改标记：ZY-ERP-20261219-公共订单调整，补充订单调整单的隔离升级与审批契约验证入口。
最近测试时间：2026-12-19；测试人员：JY（Codex 辅助）；测试状态：PostgreSQL 16 隔离新建及重复升级通过。
-->
# 织云测试资产

复现缺陷或开始联调前，先按业务名、接口名、单据类型搜索这里和对应模块。已有用例缺少某个边界时，优先补断言。一个场景只维护一份源码。

## 内部资料防误提交回归

在仓库根目录执行 `python3 -B -m unittest discover -s scripts -p 'test_internal_docs_gate.py'` 和 `python3 -B -m unittest discover -s scripts -p 'test_delivery_gate.py'`。需要 Python 3 和 Git。仅用临时仓库与合成文本，验证正常文件放行、受限资料被拦截、诊断不泄露正文和推送历史检查。临时数据由用例回收。禁止使用真实内部档案或公开远端测试拦截。

## 去哪里找

以下命令从仓库根执行。涉及真实接口或浏览器前，先确认测试身份、隔离环境和写入范围。

| 用途 | 位置及入口 |
|---|---|
| 订单、审批、投产、用料等定向回归 | [回归分组](../.agents/skills/zhiyun-regression/scripts/run.py)，例如 `python3 -B .agents/skills/zhiyun-regression/scripts/run.py order --layer frontend` |
| 前端组件、计算、浏览器场景 | [frontend/tests](../frontend/tests)，运行 `(cd frontend && pnpm test)`。浏览器脚本另查其启动条件 |
| Java 业务及模块集成测试 | 各模块的 `src/test/java` 和 `src/test/resources`，例如 [管理模块](../RuoYi-Vue-Plus/ruoyi-admin/src/test/java)。按模块和测试类选择，先隔离数据库及外部服务 |
| 仓库工具、Git 规则 | [scripts](../scripts)，运行 `python3 -B -m unittest discover -s scripts -p 'test_*.py'` 与 `sh scripts/test_pre_commit.sh` |
| 跨模块、跨版本、跨服务测试 | [integration](integration)，见下方场景表。按场景显式运行，不会被前端或 Maven 测试自动执行 |

跨模块端到端脚本放 `tests/e2e/`，多场景共用的脱敏样例和预期结果放 `tests/fixtures/`，共用辅助程序放 `tests/helpers/`。首次有实际内容时再建目录。单模块独用的夹具跟随对应测试。数据库正式迁移仍由 [sql](../sql) 管理。

## 跨模块场景

| 场景 | 可复跑入口 | 前置条件与判定 |
|---|---|---|
| 款式 SKU、自主订单与打印相关升级 | [升级回归](integration/sku-order-upgrade.sh) · `bash tests/integration/sku-order-upgrade.sh` | 可信的完整 Git 检出，包含基线 `e42fe82`，普通用户及 PostgreSQL 16 服务端与客户端工具。使用独立临时实例，检查增量重复执行和备份恢复，非零退出须排查。该用例只覆盖指定历史升级路径 |
| 公共订单调整新库、历史升级与审批快照 | [调整单升级回归](integration/order-adjustment-upgrade.sh) · `bash tests/integration/order-adjustment-upgrade.sh` | 包含基线 `f93493f` 的可信检出、普通用户及 PostgreSQL 16。临时实例检查空库、重复升级、历史订单及授权保留、作废和同源在途唯一约束。传入 Maven 命令可在同轮新库运行 `OrderAdjustmentApprovalContractTest`，引擎调用由测试替身处理 |

新增共享场景时，在表中写明用途、入口、依赖与通过条件，脚本内注明写入范围、清理办法、维护模块及失败后如何复现。提交前从干净状态连续运行两次，验证断言有效、结果可重复、无额外业务写入。不能共享的数据用生成器或合成样例代替。

## 留下什么，清理什么

- **保留并纳入版本管理**　有稳定断言的缺陷复现、权限与历史兼容回归、可复用的联调脚本、样例生成器和预期结果。首次发现的高风险缺陷也应保留反例，无须等第二次复发。
- **暂时保留**　尚未解决的问题先保存最小复现和必要证据。任务中写明负责人、保存位置及清理条件。用户指定保留的样单、档案和验收文件持续保留，未经授权不清理。
- **本轮结束后清理**　一次性探针、临时库、缓存、生成的 PDF、导出文件和成功运行的原始日志等。优先使用系统私有临时目录，需要跨进程查看时放 `tests/.runs/<任务>/<运行编号>/`。每次运行独立，核对归属后只清本轮目录。该目录已忽略，仍禁止存放真实凭据。
- **长期记录结论**　将版本、命令、结果和必要的脱敏证据位置写入[测试与验收清单](../Docs/项目记录/测试与验收清单.md)或对应任务。用于断言的基准文件须与实际输出分开，禁止用失败结果直接覆盖预期。

淘汰测试前核对调用方、替代用例与覆盖范围，在同一变更中更新索引和相关命令并复审。不得按文件名、日期或是否未跟踪批量删除。

## Flyway 隔离回归

[隔离试验结果和已知边界](../Docs/项目记录/2026-12-19-Flyway隔离验证.md)。在可信完整 Git 检出中以普通用户运行。需要 Linux、PostgreSQL 16、Python 3、Git、ripgrep 和 Flyway OSS CLI。验证使用 [11.8.2 Linux x64 压缩包](https://repo.maven.apache.org/maven2/org/flywaydb/flyway-commandline/11.8.2/flyway-commandline-11.8.2-linux-x64.tar.gz)，本次文件 SHA-256 为 `66cb1221fbb467484b40d137e45d2a92a5a2e2a4f37b73c3aba3afd81b39d909`。CLI 放在仓库外，版本固定仅供复现。

```bash
export FLYWAY_BIN=/absolute/path/flyway-11.8.2/flyway
bash tests/integration/flyway-order-upgrade.sh
bash tests/integration/flyway-branches.sh
bash tests/integration/flyway-drift.sh
```

- [新库和历史升级](integration/flyway-order-upgrade.sh)使用专属实例。脚本为 JDBC 临时开放本机回环随机端口，校验随机实例标记，退出时停止并清理。内部 `--run` 仅供受信任的隔离用例使用。
- [分支组合](integration/flyway-branches.sh)在临时 Git 仓库和合成数据上验证正常组合、重复编号、字段冲突、篡改和低版本迟到。预期拒绝时也应核对实际结构、数据和版本记录。
- [列类型漂移与事务回滚](integration/flyway-drift.sh)在合成库将整数改成文本。预期历史校验仍通过，目录对比能发现差异。随后故意违反非空约束，验证本次加列、数据和历史是否一同回滚。

这些脚本不接收业务库地址，不参与应用启动。任何非预期失败都应停止放行，禁止在共享环境用清库或重写历史消除错误。

统一投产回归使用 `integration/order-adjustment-upgrade.sh` 创建隔离 PostgreSQL，核对历史客户投产快照、双来源迁移重跑，再以隔离库环境运行 OrderAdjustmentContractTest、UnifiedProductionPlanTest、SelfOrderContractTest 和 BrandReferenceContractTest。Flyway 演练使用 `integration/flyway-order-upgrade.sh` 的 V14。生产计划工作台回归另含 ProductionWorkbenchTest 和 ProductionPlanWorkTest，核对双来源、分项权限、分次到料与跨单汇总。不得指向业务库。

工作台双来源回归按顺序追加自主投产分项来源、自主投产物料需求迁移。Flyway 校验至第 16 项，隔离库运行 ProductionWorkbenchTest、ProductionScheduleBomBasisTest 和 OutputDemandBomBasisTest。

### 生产工作台和班组执行

- 在 frontend 运行 `pnpm exec vitest run --config vitest.config.ts tests/productionWorkbench.vitest.js tests/workbenchDemand.vitest.js tests/productionTaskPanel.vitest.js`。核对范围联动、预算与正式量、领退料、完工和独立班组入口。
- 在仓库根目录运行 `bash tests/integration/order-adjustment-upgrade.sh bash -c 'cd RuoYi-Vue-Plus && ./mvnw -B -pl ruoyi-admin -am -DskipTests=false -Dtest=ProductionTaskTest -Dsurefire.failIfNoSpecifiedTests=false test'`。核对 6 项执行且未跳过。隔离实例中的领料、退料、两班组部分交接用真实数据库，BOM 需求、身份与权限使用测试替身。工作台浏览器实测另行记录。
