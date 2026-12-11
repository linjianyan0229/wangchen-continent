package com.wangchen;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class WangchenApplication {
    public static void main(String[] args) {
        SpringApplication.run(WangchenApplication.class, args);
    }
}

