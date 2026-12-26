package com.sixdegrees;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.sixdegrees.mapper")
public class SixDegreesApplication {

    public static void main(String[] args) {
        SpringApplication.run(SixDegreesApplication.class, args);
    }
}
