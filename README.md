# 基金持仓实时盈亏看板（Java 版）

一个基于 Spring Boot 的本地 Web 应用：录入你的基金持仓，自动拉取盘中估值 / 官方净值，实时计算盈亏，用图表展示净值走势。支持上传持仓截图 OCR 识别录入。

---

## 一、环境要求

- JDK 8（本机已具备）
- Maven 3.6+（本机已具备）
- MySQL 8（本机已安装，服务名 `MySQL80`）

## 二、数据库准备（一次性）

### 1. 启动 MySQL 服务

以**管理员身份**打开 PowerShell：

```powershell
Start-Service MySQL80
```ss

### 2. 创建专用库和账号

用 root 登录 MySQL（会提示输入 root 密码）：

```powershell
& "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -uroot -p
```

在 MySQL 命令行执行（把密码改成你自己的）：

```sql
CREATE DATABASE IF NOT EXISTS fund_tracker DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
CREATE USER IF NOT EXISTS 'fundtracker'@'localhost' IDENTIFIED BY 'fundtracker';
GRANT ALL PRIVILEGES ON fund_tracker.* TO 'fundtracker'@'localhost';
FLUSH PRIVILEGES;
EXIT;
```

### 3. 修改配置

编辑 `src/main/resources/application.properties`，把数据库账号密码改成上面设置的：1111

```properties
spring.datasource.password=fundtracker
```
spring.datasource.username=fundtracker

> 表结构由项目启动时根据 `schema.sql` 自动创建，无需手动建表。

## 三、运行

在项目根目录执行：

```bash
mvn spring-boot:run
```

看到 `Started FundTrackerApplication` 后，浏览器打开：

```
http://localhost:8080/fund/
```

### 打成 jar 运行（可选）

```bash
mvn clean package -DskipTests
java -jar target/fund-tracker-1.0.0.jar
```

## 四、功能说明

| 功能 | 说明 |
|---|---|
| 盈亏汇总 | 总成本、当前市值、累计盈亏、今日盈亏、收益率 |
| 持仓明细 | 份额、成本价、当前净值、持有金额、盈亏、当日盈亏、净值类型 |
| 盘中估值 | 交易时段(9:30-11:30 / 13:00-15:00)自动用天天基金估值，约 1 分钟刷新一次 |
| 官方净值 | 收盘后自动切换为官方净值，数据准确 |
| 净值走势 | 右侧图表展示所选基金近 60 天单位净值曲线 |
| 自动刷新 | 前端每分钟自动刷新；后端交易日每 5 分钟定时拉取并缓存净值 |
| 图片识别 | 上传持仓截图，OCR 识别基金代码/份额/成本，人工确认后入库 |
| 手动录入 | 新增/编辑持仓，输入 6 位基金代码后自动带出名称和净值 |

## 五、数据源（2026-12-18 实测可用）

| 用途 | 接口 | 说明 |
|---|---|---|
| 盘中估值 | `fundcomapi.tiantianfunds.com/mm/newCore/FundValuationLast` | 天天基金新批量估值接口；老接口 `fundgz` 已被监管下线 |
| 官方净值 | `api.fund.eastmoney.com/f10/lsjz` | 收盘后准确净值，需带 Referer |
| 历史走势 | 同上，落库到 `fund_nav` 表 | 供 ECharts 绘图 |

> **重要说明**：2026 年 1 月底起，证监会要求全行业下架基金"盘中实时估值"功能，支付宝、天天基金 APP 端均已关闭。本项目通过仍在服务的公开接口获取估值数据，**估值基于滞后的季报持仓推算，与最终净值存在偏差（主动混合基金平均偏差约 0.8%，极端可超 3%）**，仅供参考，最终收益以官方净值为准。本项目仅做数据展示与计算，不构成任何投资建议。

## 六、启用图片 OCR 识别（可选）

不配置 OCR 时，图片识别入口会提示"未配置"，但手动录入功能完全正常。如需启用：

1. 注册[百度智能云](https://cloud.baidu.com/)，创建「文字识别 OCR」应用，拿到 `AppID`、`API Key`、`Secret Key`（有免费额度）。
2. 修改 `application.properties`：

```properties
ocr.baidu.enable=true
ocr.baidu.app-id=你的AppID
ocr.baidu.api-key=你的APIKey
ocr.baidu.secret-key=你的SecretKey
```

3. 重启项目，点击「图片识别持仓」上传截图即可。识别结果会逐条列出，**请核对基金代码/份额/成本无误后再导入**。

## 七、上云部署（后续）

当前为本地 H2 之外的 MySQL 直连方案，上云时：

1. 云服务器安装 MySQL，执行同样的建库建表（或直接导入本地 `fund_tracker` 库）。
2. 修改 `application.properties` 的数据库地址、账号、密码，并把 `allowPublicKeyRetrieval=true`（MySQL 8 默认认证插件所需，新版 JDBC 驱动已兼容，无需改服务配置）。
3. 打包：`mvn clean package -DskipTests`，把 jar 部署到服务器运行。
4. 用 Nginx 反向代理 + 域名访问；注意云服务器安全组放行 8080（或 Nginx 的 80/443）。

> 前端 ECharts 通过 CDN 加载，上云后如需完全内网访问，可把 `echarts.min.js` 下载到本地 `static/` 目录并改 `index.html` 引用路径。

## 八、常见问题

- **启动报数据库连接失败**：确认 MySQL80 服务已启动，账号密码正确，`fund_tracker` 库已创建。
- **估值显示"暂无行情"**：非交易时段或该基金无估值接口数据时自动降级为官方净值；两者都拿不到才显示暂无。
- **净值走势为空**：首次运行需先让系统在交易日拉取一次官方净值（行情请求时会自动落库），隔天再查看即有历史数据。
