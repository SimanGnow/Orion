package com.orion.example;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.cache.annotation.EnableCaching;

@EnableCaching
@SpringBootApplication
@EntityScan("com.orion.example.domain")
public class ExampleApp {
    public static void main(String[] args){
        SpringApplication.run(ExampleApp.class);
    }
}
