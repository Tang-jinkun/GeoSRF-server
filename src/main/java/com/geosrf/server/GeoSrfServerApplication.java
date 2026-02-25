package com.geosrf.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

@SpringBootApplication
@EnableJpaRepositories(basePackages = {
    "com.geosrf.server.user",
    "com.geosrf.server.memory",
    "com.geosrf.server.model",
    "com.geosrf.server.asset",
    "com.geosrf.server.knowledge"
})
@EnableMongoRepositories(basePackages = {
    "com.geosrf.server.catalog",
    "com.geosrf.server.run"
})
public class GeoSrfServerApplication {
  public static void main(String[] args) {
    SpringApplication.run(GeoSrfServerApplication.class, args);
  }
}
