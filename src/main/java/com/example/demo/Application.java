package com.example.demo;

import com.example.demo.common.CommonFunctions;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import org.apache.kafka.common.serialization.StringSerializer;

@SpringBootApplication
@EnableKafka  // 確保這行有加上去
public class Application {
    @Autowired
    private CommonFunctions commonFunctions;


	public static void main(String[] args) {
		SpringApplication.run(Application.class, args);
	}
	
}
