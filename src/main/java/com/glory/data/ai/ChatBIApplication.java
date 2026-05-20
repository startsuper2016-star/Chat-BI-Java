package com.glory.data.ai;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.glory.data.ai.mapper")
public class ChatBIApplication {

	public static void main(String[] args) {
		SpringApplication.run(ChatBIApplication.class, args);
	}

}
