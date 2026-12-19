package com.fundtracker;

import com.fundtracker.mapper.FundNavMapper;
import com.fundtracker.model.FundQuote;
import com.fundtracker.service.FundDataService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证行情接口在 Java 端能正确拉取与解析（Mapper 用 Mock，不依赖 MySQL）
 */
@SpringBootTest(properties = {
        "spring.sql.init.mode=never",
        "app.schedule.enabled=false"
})
public class FundDataServiceTest {

    @Autowired
    private FundDataService fundDataService;

    @MockBean
    private FundNavMapper fundNavMapper;

    @Test
    void testFetchQuotes() {
        Map<String, FundQuote> quotes = fundDataService.getQuotes(
                Arrays.asList("000001", "110022", "161725"));

        assertNotNull(quotes);
        FundQuote q = quotes.get("161725");
        assertNotNull(q, "应返回招商中证白酒的行情");
        System.out.println("=== 行情解析结果 ===");
        quotes.forEach((code, quote) -> {
            System.out.printf("%s %s | 单位净值=%s | 估值=%s | 估值涨跌=%s%% | 类型=%s | 来源=%s%n",
                    code, quote.getFundName(), quote.getUnitNav(), quote.getEstimateNav(),
                    quote.getEstimateRate(), quote.getNavType(), quote.getSource());
        });
        assertNotNull(q.getUnitNav(), "官方净值不应为空");
    }
}
