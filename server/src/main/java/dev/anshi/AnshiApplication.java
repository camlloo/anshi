package dev.anshi;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@MapperScan("dev.anshi.persistence.mapper")
@ConfigurationPropertiesScan
public class AnshiApplication {

    public static void main(String[] args) {
        SpringApplication.run(AnshiApplication.class, args);
    }
}
