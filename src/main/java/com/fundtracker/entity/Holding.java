package com.fundtracker.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 基金持仓实体
 */
@Data
@TableName("holding")
public class Holding {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 基金代码 */
    private String fundCode;

    /** 基金名称 */
    private String fundName;

    /** 持有份额 */
    private BigDecimal shares;

    /** 成本单价（每份成本） */
    private BigDecimal costPrice;

    /** 首次买入日期 */
    private LocalDate buyDate;

    /** 备注 */
    private String remark;

    /** 逻辑删除 */
    @TableLogic
    private Integer deleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    // ============ 以下为查询时动态计算字段，不入库 ============

    /** 当前净值（盘中估值或官方净值） */
    @TableField(exist = false)
    private BigDecimal currentNav;

    /** 净值类型：estimate=盘中估值 / official=官方净值 */
    @TableField(exist = false)
    private String navType;

    /** 估值/净值时间 */
    @TableField(exist = false)
    private String navTime;

    /** 持有金额 = 份额 × 当前净值 */
    @TableField(exist = false)
    private BigDecimal marketValue;

    /** 持仓成本 = 份额 × 成本单价 */
    @TableField(exist = false)
    private BigDecimal costAmount;

    /** 累计盈亏 = 持有金额 - 成本 */
    @TableField(exist = false)
    private BigDecimal profit;

    /** 累计收益率(%) */
    @TableField(exist = false)
    private BigDecimal profitRate;

    /** 当日涨跌额 = 份额 × (当前净值 - 昨日净值) */
    @TableField(exist = false)
    private BigDecimal dayProfit;

    /** 当日涨跌幅(%) */
    @TableField(exist = false)
    private BigDecimal dayRate;
}
