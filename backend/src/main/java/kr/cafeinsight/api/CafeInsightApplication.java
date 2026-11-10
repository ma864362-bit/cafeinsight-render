package kr.cafeinsight.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CafeInsightApplication {

	public static void main(String[] args) {
		SpringApplication.run(CafeInsightApplication.class, args);
	}

}

