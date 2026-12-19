package com.fundtracker.model;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 单只基金行情快照（汇总多个数据源后的结果）
 */
@Data
public class FundQuote {
    /** 基金代码 */
    private String fundCode;
    /** 基金名称 */
    private String fundName;

    /** 单位净值（官方昨日净值 / 最新净值） */
    private BigDecimal unitNav;
    /** 盘中估值净值（收盘后为 null） */
    private BigDecimal estimateNav;
    /** 估值涨跌幅(%)（收盘后为 null） */
    private BigDecimal estimateRate;
    /** 净值日期（官方净值对应日期） */
    private String navDate;
    /** 估值时间 */
    private String estimateTime;

    /** 实际采用的展示净值 = 盘中优先估值，否则官方净值 */
    private BigDecimal displayNav;
    /** 净值类型：estimate / official */
    private String navType;
    /** 数据来源 */
    private String source;
    /** 是否正常取到数据 */
    private boolean success;
    /** 错误信息 */
    private String error;
}
