package com.fundtracker.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fundtracker.entity.Holding;
import com.fundtracker.mapper.HoldingMapper;
import com.fundtracker.model.FundQuote;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 持仓 + 盈亏计算服务
 */
@Service
public class HoldingService {

    @Resource
    private HoldingMapper holdingMapper;

    @Resource
    private FundDataService fundDataService;

    /** 查询全部持仓（不含行情） */
    public List<Holding> listAll() {
        return holdingMapper.selectList(new LambdaQueryWrapper<Holding>()
                .orderByDesc(Holding::getCreateTime));
    }

    /** 查询持仓并计算实时盈亏 */
    public List<Holding> listWithProfit() {
        List<Holding> holdings = listAll();
        if (holdings.isEmpty()) return holdings;

        List<String> codes = holdings.stream()
                .map(Holding::getFundCode).filter(Objects::nonNull).distinct()
                .collect(Collectors.toList());
        Map<String, FundQuote> quotes = fundDataService.getQuotes(codes);

        for (Holding h : holdings) {
            FundQuote q = quotes.get(h.getFundCode());
            fillProfit(h, q);
        }
        return holdings;
    }

    /** 用行情填充持仓的盈亏字段 */
    private void fillProfit(Holding h, FundQuote q) {
        BigDecimal shares = nvl(h.getShares());
        BigDecimal cost = nvl(h.getCostPrice());
        BigDecimal costAmount = shares.multiply(cost).setScale(2, RoundingMode.HALF_UP);
        h.setCostAmount(costAmount);

        if (q == null || !q.isSuccess() || q.getDisplayNav() == null) {
            h.setNavType("unavailable");
            h.setProfit(BigDecimal.ZERO.setScale(2));
            h.setProfitRate(BigDecimal.ZERO.setScale(2));
            return;
        }

        BigDecimal nav = q.getDisplayNav();
        h.setCurrentNav(nav);
        h.setNavType(q.getNavType());
        h.setNavTime(q.getEstimateTime() != null ? q.getEstimateTime() : q.getNavDate());

        BigDecimal marketValue = shares.multiply(nav).setScale(2, RoundingMode.HALF_UP);
        h.setMarketValue(marketValue);
        BigDecimal profit = marketValue.subtract(costAmount).setScale(2, RoundingMode.HALF_UP);
        h.setProfit(profit);

        if (costAmount.compareTo(BigDecimal.ZERO) != 0) {
            h.setProfitRate(profit.multiply(BigDecimal.valueOf(100))
                    .divide(costAmount, 2, RoundingMode.HALF_UP));
        } else {
            h.setProfitRate(BigDecimal.ZERO.setScale(2));
        }

        // 当日盈亏：估值为准，用估值涨跌幅反推昨日净值
        if ("estimate".equals(q.getNavType()) && q.getEstimateRate() != null) {
            BigDecimal dayRate = q.getEstimateRate();
            // 当日涨跌额 = 持有金额 - 持有金额/(1+rate/100)
            BigDecimal prevValue = marketValue.divide(
                    BigDecimal.ONE.add(dayRate.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)),
                    2, RoundingMode.HALF_UP);
            h.setDayProfit(marketValue.subtract(prevValue).setScale(2, RoundingMode.HALF_UP));
            h.setDayRate(dayRate);
        } else if ("official".equals(q.getNavType())) {
            // 官方净值模式：日涨跌幅可从历史接口补充，这里留空由前端展示累计
            h.setDayProfit(BigDecimal.ZERO.setScale(2));
            h.setDayRate(BigDecimal.ZERO.setScale(2));
        }
    }

    /** 盈亏汇总 */
    public Map<String, Object> summary() {
        List<Holding> holdings = listWithProfit();
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal totalValue = BigDecimal.ZERO;
        BigDecimal totalProfit = BigDecimal.ZERO;
        BigDecimal totalDayProfit = BigDecimal.ZERO;
        int validCount = 0;

        for (Holding h : holdings) {
            totalCost = totalCost.add(nvl(h.getCostAmount()));
            totalValue = totalValue.add(nvl(h.getMarketValue()));
            totalProfit = totalProfit.add(nvl(h.getProfit()));
            totalDayProfit = totalDayProfit.add(nvl(h.getDayProfit()));
            if (!"unavailable".equals(h.getNavType())) validCount++;
        }

        BigDecimal totalRate = totalCost.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO.setScale(2)
                : totalProfit.multiply(BigDecimal.valueOf(100))
                    .divide(totalCost, 2, RoundingMode.HALF_UP);

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("holdingCount", holdings.size());
        map.put("validCount", validCount);
        map.put("totalCost", totalCost.setScale(2, RoundingMode.HALF_UP));
        map.put("totalValue", totalValue.setScale(2, RoundingMode.HALF_UP));
        map.put("totalProfit", totalProfit.setScale(2, RoundingMode.HALF_UP));
        map.put("totalRate", totalRate);
        map.put("totalDayProfit", totalDayProfit.setScale(2, RoundingMode.HALF_UP));
        map.put("tradingTime", fundDataService.isTradingTime());
        map.put("updateTime", new Date());
        return map;
    }

    /** 新增/编辑持仓 */
    public Holding save(Holding h) {
        if (h.getFundCode() != null) h.setFundCode(h.getFundCode().trim());
        if (h.getId() == null) {
            holdingMapper.insert(h);
        } else {
            holdingMapper.updateById(h);
        }
        return h;
    }

    /** 按 id 删除（逻辑删除） */
    public void deleteById(Long id) {
        holdingMapper.deleteById(id);
    }

    /** 按基金代码查单条 */
    public Holding getByCode(String code) {
        return holdingMapper.selectOne(new LambdaQueryWrapper<Holding>()
                .eq(Holding::getFundCode, code));
    }

    private BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
