-- ============================================================
-- 基金持仓跟踪系统 建表语句（MySQL 8）
-- 使用 IF NOT EXISTS，重复启动安全
-- ============================================================

-- 持仓表
CREATE TABLE IF NOT EXISTS `holding` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `fund_code`   VARCHAR(10)  NOT NULL COMMENT '基金代码',
    `fund_name`   VARCHAR(100) DEFAULT NULL COMMENT '基金名称',
    `shares`      DECIMAL(18,4) NOT NULL COMMENT '持有份额',
    `cost_price`  DECIMAL(18,6) NOT NULL COMMENT '成本单价（每份成本）',
    `buy_date`    DATE         DEFAULT NULL COMMENT '首次买入日期',
    `remark`      VARCHAR(255) DEFAULT NULL COMMENT '备注',
    `deleted`     TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_fund_code` (`fund_code`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='基金持仓表';

-- 净值缓存表：每天收盘后落一条官方净值，用于历史走势图
CREATE TABLE IF NOT EXISTS `fund_nav` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `fund_code`   VARCHAR(10)  NOT NULL COMMENT '基金代码',
    `nav_date`    DATE         NOT NULL COMMENT '净值日期',
    `unit_nav`    DECIMAL(18,6) NOT NULL COMMENT '单位净值',
    `accum_nav`   DECIMAL(18,6) DEFAULT NULL COMMENT '累计净值',
    `change_rate` DECIMAL(10,4) DEFAULT NULL COMMENT '日涨跌幅(%)',
    `source`      VARCHAR(20)  DEFAULT 'eastmoney' COMMENT '数据来源',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '写入时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code_date` (`fund_code`, `nav_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='基金净值历史表';
