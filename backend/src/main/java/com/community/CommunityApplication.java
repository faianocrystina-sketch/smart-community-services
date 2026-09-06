package com.community;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import java.util.TimeZone;

@SpringBootApplication
@MapperScan("com.community.persistence")
public class CommunityApplication {
    static { TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai")); }
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        SpringApplication.run(CommunityApplication.class, args);
    }
}
