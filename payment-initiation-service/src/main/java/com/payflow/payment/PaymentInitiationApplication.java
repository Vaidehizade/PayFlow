package com.payflow.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.payflow")
@EnableScheduling
public class PaymentInitiationApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentInitiationApplication.class, args);
    }
}
