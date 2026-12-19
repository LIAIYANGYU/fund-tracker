package com.fundtracker.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 基金净值历史（收盘后落库，用于走势图）
 */
@Data
@TableName("fund_nav")
public class FundNav {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String fundCode;

    private LocalDate navDate;

    /** 单位净值 */
    private BigDecimal unitNav;

    /** 累计净值 */
    private BigDecimal accumNav;

    /** 日涨跌幅(%) */
    private BigDecimal changeRate;

    private String source;

    private LocalDateTime createTime;
}
