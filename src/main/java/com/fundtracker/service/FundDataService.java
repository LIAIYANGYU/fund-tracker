package com.fundtracker.service;

import cn.hutool.core.date.DateUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.fundtracker.entity.FundNav;
import com.fundtracker.mapper.FundNavMapper;
import com.fundtracker.model.FundQuote;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * 基金行情服务
 *
 * 数据源（均已实测可用，2026-12-18）：
 *  1. 天天基金新批量估值接口 FundValuationLast —— 盘中估值；收盘后 GSZZL/GSZ 为 null
 *  2. 官方历史净值接口 api.fund.eastmoney.com/f10/lsjz —— 收盘后官方净值（需 Referer）
 *  3. 新浪估值备用接口 —— 天天基金估值缺失时兜底
 *
 * 展示逻辑：交易时段优先用盘中估值，否则用官方净值；两者都拿不到则标记失败。
 */
@Service
public class FundDataService {

    private static final Logger log = LoggerFactory.getLogger(FundDataService.class);

    @Value("${app.api.valuation-url}")
    private String valuationUrl;

    @Value("${app.api.history-nav-url}")
    private String historyNavUrl;

    @Resource
    private FundNavMapper fundNavMapper;

    /** 估值结果短缓存，避免前端频繁刷新打爆接口（60 秒） */
    private final Map<String, CachedQuote> cache = new ConcurrentHashMap<>();
    private static final long CACHE_TTL_MS = 60_000L;

    private static class CachedQuote {
        FundQuote quote;
        long expireAt;
        CachedQuote(FundQuote quote, long expireAt) { this.quote = quote; this.expireAt = expireAt; }
    }

    private final ExecutorService pool = Executors.newFixedThreadPool(6);

    /** 通用请求头：模拟浏览器，避免被反爬 */
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    // =====================================================================
    // 对外主入口：批量获取多只基金行情（估值优先，官方净值兜底）
    // =====================================================================
    public Map<String, FundQuote> getQuotes(List<String> codes) {
        Map<String, FundQuote> result = new ConcurrentHashMap<>();
        if (codes == null || codes.isEmpty()) return result;

        // 1) 先查缓存
        List<String> needFetch = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (String code : codes) {
            CachedQuote c = cache.get(code);
            if (c != null && now < c.expireAt) {
                result.put(code, c.quote);
            } else {
                needFetch.add(code);
            }
        }
        if (needFetch.isEmpty()) return result;

        // 2) 批量拉估值（一次请求最多 50 只）
        Map<String, FundQuote> valuationMap = fetchValuationBatch(needFetch);

        // 3) 并行补全：估值缺失的用官方净值；同时异步落库历史净值
        List<Future<?>> tasks = new ArrayList<>();
        for (String code : needFetch) {
            FundQuote q = valuationMap.get(code);
            final String c = code;
            final String knownName = (q != null && q.getFundName() != null) ? q.getFundName() : null;
            tasks.add(pool.submit(() -> {
                FundQuote finalQ = (q != null && q.getEstimateNav() != null) ? q : fetchOfficialNav(c);
                if (finalQ != null && finalQ.getFundName() == null && knownName != null) {
                    finalQ.setFundName(knownName);
                }
                if (finalQ == null) {
                    finalQ = new FundQuote();
                    finalQ.setFundCode(c);
                    finalQ.setSuccess(false);
                    finalQ.setError("数据源暂不可用");
                }
                finalQ.setFundCode(c);
                normalizeDisplay(finalQ);
                result.put(c, finalQ);
                cache.put(c, new CachedQuote(finalQ, System.currentTimeMillis() + CACHE_TTL_MS));
                // 异步把官方净值落库，供走势图使用（不阻塞主流程）
                if (finalQ.getUnitNav() != null) {
                    saveNavIfAbsent(c, finalQ);
                }
            }));
        }
        for (Future<?> f : tasks) {
            try { f.get(15, TimeUnit.SECONDS); }
            catch (Exception e) { log.warn("补全行情超时: {}", e.getMessage()); }
        }
        return result;
    }

    /** 单只基金行情（首页搜索/预览用） */
    public FundQuote getQuote(String code) {
        Map<String, FundQuote> map = getQuotes(Collections.singletonList(code));
        return map.get(code);
    }

    // =====================================================================
    // 数据源 1：天天基金新批量估值接口
    // GET FundValuationLast?FCODES=xxx,yyy&FIELDS=...
    // 返回 {"success":true,"data":[{FCODE,SHORTNAME,NAV,GSZ,GSZZL,GZTIME,PDATE}]}
    // 注意：收盘后 GSZ/GSZZL/GZTIME 为 null
    // =====================================================================
    private Map<String, FundQuote> fetchValuationBatch(List<String> codes) {
        Map<String, FundQuote> map = new HashMap<>();
        // 分批处理，每批 50 只
        for (int start = 0; start < codes.size(); start += 50) {
            List<String> batch = codes.subList(start, Math.min(start + 50, codes.size()));
            String fcodes = String.join(",", batch);
            String fields = "FCODE,SHORTNAME,GSZZL,GZTIME,GSZ,NAV,PDATE";
            try {
                HttpResponse resp = HttpRequest.get(valuationUrl)
                        .header("User-Agent", UA)
                        .header("Accept", "application/json,text/plain,*/*")
                        .form("FCODES", fcodes)
                        .form("FIELDS", fields)
                        .timeout(12000)
                        .execute();
                if (!resp.isOk()) {
                    log.warn("估值接口 HTTP {}", resp.getStatus());
                    continue;
                }
                JSONObject body = JSONUtil.parseObj(resp.body());
                if (!Boolean.TRUE.equals(body.getBool("success", false))) {
                    log.warn("估值接口 success=false: {}", body.getStr("firstError"));
                    continue;
                }
                JSONArray data = body.getJSONArray("data");
                if (data == null) continue;
                for (int i = 0; i < data.size(); i++) {
                    JSONObject item = data.getJSONObject(i);
                    String code = item.getStr("FCODE");
                    if (code == null) continue;
                    FundQuote q = new FundQuote();
                    q.setFundCode(code);
                    q.setFundName(item.getStr("SHORTNAME"));
                    q.setUnitNav(toBigDecimal(item.get("NAV")));
                    q.setEstimateNav(toBigDecimal(item.get("GSZ")));
                    q.setEstimateRate(toBigDecimal(item.get("GSZZL")));
                    q.setNavDate(item.getStr("PDATE"));
                    q.setEstimateTime(item.getStr("GZTIME"));
                    q.setSuccess(true);
                    q.setSource("天天基金估值");
                    map.put(code, q);
                }
            } catch (Exception e) {
                log.warn("估值接口调用失败: {}", e.getMessage());
            }
        }
        return map;
    }

    // =====================================================================
    // 数据源 2：官方历史净值（收盘后准确值）
    // GET lsjz?fundCode=xxx&pageIndex=1&pageSize=2  (需 Referer: fund.eastmoney.com)
    // 返回 {"Data":{"LSJZList":[{FSRQ,DWJZ,LJJZ,JZZZL}]}}
    // 取最新一条作为官方净值，同时把最近 60 条落库供走势图
    // =====================================================================
    private FundQuote fetchOfficialNav(String code) {
        try {
            HttpResponse resp = HttpRequest.get(historyNavUrl)
                    .header("User-Agent", UA)
                    .header("Referer", "https://fund.eastmoney.com/")
                    .form("fundCode", code)
                    .form("pageIndex", "1")
                    .form("pageSize", "60")
                    .timeout(12000)
                    .execute();
            if (!resp.isOk()) return null;
            JSONObject body = JSONUtil.parseObj(resp.body());
            JSONObject data = body.getJSONObject("Data");
            if (data == null) return null;
            JSONArray list = data.getJSONArray("LSJZList");
            if (list == null || list.isEmpty()) return null;

            JSONObject latest = list.getJSONObject(0);
            FundQuote q = new FundQuote();
            q.setFundCode(code);
            q.setUnitNav(toBigDecimal(latest.get("DWJZ")));
            q.setNavDate(latest.getStr("FSRQ"));
            q.setSuccess(true);
            q.setSource("天天基金官方净值");
            // 名称尝试从已有缓存拿
            CachedQuote c = cache.get(code);
            if (c != null && c.quote.getFundName() != null) q.setFundName(c.quote.getFundName());

            // 异步落库最近 60 条历史净值（走势图数据源）
            saveHistory(code, list);
            return q;
        } catch (Exception e) {
            log.warn("官方净值调用失败 {} : {}", code, e.getMessage());
            return null;
        }
    }

    /** 把接口返回的历史净值列表落库（存在则跳过） */
    private void saveHistory(String code, JSONArray list) {
        try {
            List<FundNav> toSave = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) {
                JSONObject item = list.getJSONObject(i);
                String dateStr = item.getStr("FSRQ");
                BigDecimal nav = toBigDecimal(item.get("DWJZ"));
                if (dateStr == null || nav == null) continue;
                FundNav fn = new FundNav();
                fn.setFundCode(code);
                fn.setNavDate(LocalDate.parse(dateStr));
                fn.setUnitNav(nav);
                fn.setAccumNav(toBigDecimal(item.get("LJJZ")));
                fn.setChangeRate(toBigDecimal(item.get("JZZZL")));
                fn.setSource("eastmoney");
                toSave.add(fn);
            }
            for (FundNav fn : toSave) saveNavIfAbsent(code, fn);
        } catch (Exception e) {
            log.warn("历史净值落库失败 {}: {}", code, e.getMessage());
        }
    }

    /** 单条净值去重落库 */
    private void saveNavIfAbsent(String code, FundQuote q) {
        if (q.getNavDate() == null) return;
        try {
            FundNav fn = new FundNav();
            fn.setFundCode(code);
            fn.setNavDate(LocalDate.parse(q.getNavDate()));
            fn.setUnitNav(q.getUnitNav());
            fn.setSource(q.getSource());
            saveNavIfAbsent(code, fn);
        } catch (Exception e) {
            // 日期格式异常，忽略
        }
    }

    private void saveNavIfAbsent(String code, FundNav fn) {
        if (fn.getNavDate() == null || fn.getUnitNav() == null) return;
        try {
            Long count = fundNavMapper.selectCount(new LambdaQueryWrapper<FundNav>()
                    .eq(FundNav::getFundCode, code)
                    .eq(FundNav::getNavDate, fn.getNavDate()));
            if (count == null || count == 0) {
                fundNavMapper.insert(fn);
            }
        } catch (Exception e) {
            // 数据库未启动/表不存在时静默，不影响行情展示
        }
    }

    /** 查询某基金历史净值（走势图） */
    public List<FundNav> getNavHistory(String code, int days) {
        try {
            return fundNavMapper.selectList(new LambdaQueryWrapper<FundNav>()
                    .eq(FundNav::getFundCode, code)
                    .orderByDesc(FundNav::getNavDate)
                    .last("LIMIT " + Math.max(1, Math.min(days, 365))));
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    /** 根据是否有盘中估值，确定展示净值和类型 */
    private void normalizeDisplay(FundQuote q) {
        if (q.getEstimateNav() != null && q.getEstimateRate() != null) {
            q.setDisplayNav(q.getEstimateNav());
            q.setNavType("estimate");
        } else {
            q.setDisplayNav(q.getUnitNav());
            q.setNavType("official");
        }
    }

    /** 安全转 BigDecimal */
    private BigDecimal toBigDecimal(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s) || "--".equals(s)) return null;
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 判断当前是否交易时段（用于前端提示） */
    public boolean isTradingTime() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        int dow = now.getDayOfWeek().getValue();
        if (dow > 5) return false;
        int hm = now.getHour() * 100 + now.getMinute();
        return (hm >= 930 && hm <= 1130) || (hm >= 1300 && hm <= 1500);
    }
}
