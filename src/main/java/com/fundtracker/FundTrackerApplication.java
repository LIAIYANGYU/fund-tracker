package com.fundtracker;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 基金持仓实时盈亏跟踪系统 启动类
 */
@SpringBootApplication
@MapperScan("com.fundtracker.mapper")
@EnableScheduling
public class FundTrackerApplication {
    public static void main(String[] args) {
        SpringApplication.run(FundTrackerApplication.class, args);
    }
}
