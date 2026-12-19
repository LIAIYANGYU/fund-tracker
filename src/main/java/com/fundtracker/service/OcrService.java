package com.fundtracker.service;

import cn.hutool.core.codec.Base64;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 持仓截图 OCR 识别服务
 *
 * 使用百度智能云「通用文字识别(高精度版)」：
 *  1) 用 API Key + Secret Key 换取 access_token
 *  2) 上传图片 base64 识别文字
 *  3) 正则解析出基金代码/份额/成本，作为候选返回前端确认
 *
 * 未配置密钥或识别失败时，前端自动降级为手动录入，不影响主流程。
 */
@Service
public class OcrService {

    private static final Logger log = LoggerFactory.getLogger(OcrService.class);

    @Value("${ocr.baidu.enable:false}")
    private boolean ocrEnable;

    @Value("${ocr.baidu.app-id:}")
    private String appId;

    @Value("${ocr.baidu.api-key:}")
    private String apiKey;

    @Value("${ocr.baidu.secret-key:}")
    private String secretKey;

    private static final String TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token";
    private static final String OCR_URL = "https://aip.baidubce.com/rest/2.0/ocr/v1/accurate_basic";

    /** 6 位基金代码 */
    private static final Pattern FUND_CODE = Pattern.compile("(?<!\\d)[1-9]\\d{5}(?!\\d)");
    /** 金额/份额数字（支持千分位和小数） */
    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,]*\\.?\\d*");

    /** 识别结果候选 */
    public static class OcrItem {
        private String fundCode;
        private String fundName;
        private BigDecimal shares;
        private BigDecimal costPrice;
        private String rawLine;

        public OcrItem() {}
        public OcrItem(String fundCode, String rawLine) {
            this.fundCode = fundCode; this.rawLine = rawLine;
        }
        // getter/setter
        public String getFundCode() { return fundCode; }
        public void setFundCode(String fundCode) { this.fundCode = fundCode; }
        public String getFundName() { return fundName; }
        public void setFundName(String fundName) { this.fundName = fundName; }
        public BigDecimal getShares() { return shares; }
        public void setShares(BigDecimal shares) { this.shares = shares; }
        public BigDecimal getCostPrice() { return costPrice; }
        public void setCostPrice(BigDecimal costPrice) { this.costPrice = costPrice; }
        public String getRawLine() { return rawLine; }
        public void setRawLine(String rawLine) { this.rawLine = rawLine; }
    }

    /** OCR 是否可用 */
    public boolean isEnabled() {
        return ocrEnable && apiKey != null && !apiKey.trim().isEmpty()
                && secretKey != null && !secretKey.trim().isEmpty();
    }

    /**
     * 识别图片，返回候选持仓列表
     */
    public Map<String, Object> recognize(MultipartFile file) throws Exception {
        Map<String, Object> result = new LinkedHashMap<>();
        if (!isEnabled()) {
            result.put("enabled", false);
            result.put("message", "OCR 未配置密钥，请使用手动录入");
            return result;
        }

        String token = getAccessToken();
        if (token == null) {
            result.put("enabled", true);
            result.put("success", false);
            result.put("message", "百度 OCR 鉴权失败，请检查 API Key / Secret Key");
            return result;
        }

        byte[] bytes = file.getBytes();
        String imageBase64 = Base64.encode(bytes);
        HttpResponse resp = HttpRequest.post(OCR_URL)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .form("image", imageBase64)
                .form("recognize_granularity", "small")
                .form("language_type", "CHN_ENG")
                .form("access_token", token)
                .timeout(20000)
                .execute();

        if (!resp.isOk()) {
            result.put("enabled", true);
            result.put("success", false);
            result.put("message", "OCR 请求失败 HTTP " + resp.getStatus());
            return result;
        }

        JSONObject body = JSONUtil.parseObj(resp.body());
        if (body.containsKey("error_code")) {
            result.put("enabled", true);
            result.put("success", false);
            result.put("message", "OCR 错误(" + body.get("error_code") + "): " + body.getStr("error_msg"));
            return result;
        }

        JSONArray words = body.getJSONArray("words_result");
        List<String> lines = new ArrayList<>();
        if (words != null) {
            for (int i = 0; i < words.size(); i++) {
                String w = words.getJSONObject(i).getStr("words");
                if (w != null) lines.add(w.trim());
            }
        }

        List<OcrItem> items = parseHoldings(lines);
        result.put("enabled", true);
        result.put("success", true);
        result.put("lines", lines);
        result.put("items", items);
        result.put("message", "识别到 " + items.size() + " 条候选持仓，请核对后保存");
        return result;
    }

    /** 从 OCR 文本行解析持仓候选 */
    private List<OcrItem> parseHoldings(List<String> lines) {
        List<OcrItem> items = new ArrayList<>();
        Set<String> seenCodes = new LinkedHashSet<>();

        for (String line : lines) {
            Matcher m = FUND_CODE.matcher(line);
            if (!m.find()) continue;
            String code = m.group();
            if (!seenCodes.add(code)) continue;

            OcrItem item = new OcrItem(code, line);
            // 抓取该行所有数字，尝试推断份额/成本
            List<BigDecimal> nums = new ArrayList<>();
            Matcher nm = NUMBER.matcher(line.replaceAll("(?<!\\d)[1-9]\\d{5}(?!\\d)", " "));
            while (nm.find()) {
                try {
                    nums.add(new BigDecimal(nm.group().replace(",", "")));
                } catch (Exception ignored) {}
            }
            // 经验规则：份额通常 >= 成本单价；取最大的两个数，大的当份额、小的当成本
            if (nums.size() >= 2) {
                nums.sort(Comparator.reverseOrder());
                item.setShares(nums.get(0));
                item.setCostPrice(nums.get(1));
            } else if (nums.size() == 1) {
                item.setShares(nums.get(0));
            }
            items.add(item);
        }

        // 若没有一行同时含代码，则尝试跨行：代码行 + 后续数字行配对
        if (items.isEmpty()) {
            for (int i = 0; i < lines.size(); i++) {
                Matcher m = FUND_CODE.matcher(lines.get(i));
                if (!m.find()) continue;
                String code = m.group();
                if (!seenCodes.add(code)) continue;
                OcrItem item = new OcrItem(code, lines.get(i));
                // 向后看最多 3 行找数字
                for (int j = i + 1; j < Math.min(i + 4, lines.size()) && j <= i + 3; j++) {
                    Matcher nm = NUMBER.matcher(lines.get(j));
                    List<BigDecimal> nums = new ArrayList<>();
                    while (nm.find()) {
                        try { nums.add(new BigDecimal(nm.group().replace(",", ""))); }
                        catch (Exception ignored) {}
                    }
                    if (nums.size() >= 2) {
                        nums.sort(Comparator.reverseOrder());
                        item.setShares(nums.get(0));
                        item.setCostPrice(nums.get(1));
                        break;
                    }
                }
                items.add(item);
            }
        }
        return items;
    }

    /** 获取百度 access_token（带简单缓存） */
    private volatile String cachedToken;
    private volatile long tokenExpireAt;

    private String getAccessToken() {
        long now = System.currentTimeMillis();
        if (cachedToken != null && now < tokenExpireAt) return cachedToken;
        try {
            HttpResponse resp = HttpRequest.post(TOKEN_URL)
                    .form("grant_type", "client_credentials")
                    .form("client_id", apiKey)
                    .form("client_secret", secretKey)
                    .timeout(12000)
                    .execute();
            if (!resp.isOk()) return null;
            JSONObject body = JSONUtil.parseObj(resp.body());
            String token = body.getStr("access_token");
            if (token == null) return null;
            long expiresIn = body.getLong("expires_in", 2592000L);
            cachedToken = token;
            tokenExpireAt = now + (expiresIn - 3600) * 1000; // 提前 1 小时过期
            return token;
        } catch (Exception e) {
            log.warn("获取百度 token 失败: {}", e.getMessage());
            return null;
        }
    }
}
