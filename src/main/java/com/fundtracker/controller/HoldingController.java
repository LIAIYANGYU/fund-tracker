package com.fundtracker.controller;

import com.fundtracker.common.Result;
import com.fundtracker.entity.FundNav;
import com.fundtracker.entity.Holding;
import com.fundtracker.model.FundQuote;
import com.fundtracker.service.FundDataService;
import com.fundtracker.service.HoldingService;
import com.fundtracker.service.OcrService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import javax.annotation.Resource;
import java.util.*;

/**
 * 持仓 / 行情 / 盈亏 REST API
 */
@RestController
@RequestMapping("/api")
public class HoldingController {

    @Resource
    private HoldingService holdingService;

    @Resource
    private FundDataService fundDataService;

    @Resource
    private OcrService ocrService;

    /** 持仓列表（含实时盈亏） */
    @GetMapping("/holdings")
    public Result<List<Holding>> holdings() {
        return Result.ok(holdingService.listWithProfit());
    }

    /** 盈亏汇总卡片 */
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        return Result.ok(holdingService.summary());
    }

    /** 新增或编辑持仓 */
    @PostMapping("/holding")
    public Result<Holding> save(@RequestBody Holding holding) {
        if (holding.getFundCode() == null || holding.getFundCode().trim().isEmpty()) {
            return Result.fail("基金代码不能为空");
        }
        if (holding.getShares() == null || holding.getCostPrice() == null) {
            return Result.fail("份额和成本价不能为空");
        }
        return Result.ok(holdingService.save(holding));
    }

    /** 删除持仓 */
    @DeleteMapping("/holding/{id}")
    public Result<?> delete(@PathVariable Long id) {
        holdingService.deleteById(id);
        return Result.ok();
    }

    /** 预览单只基金行情（搜索/新增时用） */
    @GetMapping("/quote/{code}")
    public Result<FundQuote> quote(@PathVariable String code) {
        return Result.ok(fundDataService.getQuote(code));
    }

    /** 历史净值走势 */
    @GetMapping("/nav/{code}")
    public Result<List<FundNav>> nav(@PathVariable String code,
                                     @RequestParam(defaultValue = "60") int days) {
        List<FundNav> list = fundDataService.getNavHistory(code, days);
        Collections.reverse(list); // 转为时间正序，方便画图
        return Result.ok(list);
    }

    /** 上传持仓截图 OCR 识别 */
    @PostMapping("/ocr")
    public Result<Map<String, Object>> ocr(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) return Result.fail("文件为空");
        try {
            Map<String, Object> r = ocrService.recognize(file);
            return Result.ok(r);
        } catch (Exception e) {
            return Result.fail("识别失败: " + e.getMessage());
        }
    }

    /** OCR 配置状态（前端决定是否显示上传入口） */
    @GetMapping("/ocr/status")
    public Result<Map<String, Object>> ocrStatus() {
        Map<String, Object> m = new HashMap<>();
        m.put("enabled", ocrService.isEnabled());
        return Result.ok(m);
    }

    /** 强制刷新行情（清缓存思路：直接重新拉，缓存 60 秒自然过期；这里返回最新） */
    @PostMapping("/refresh")
    public Result<Map<String, Object>> refresh() {
        return Result.ok(holdingService.summary());
    }
}
