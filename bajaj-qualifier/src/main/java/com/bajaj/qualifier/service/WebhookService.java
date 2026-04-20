package com.bajaj.qualifier.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    @Autowired
    private RestTemplate restTemplate;

    @Value("${app.name}")
    private String name;

    @Value("${app.regNo}")
    private String regNo;

    @Value("${app.email}")
    private String email;

    private static final String GENERATE_URL =
        "https://bfhldevapigw.healthrx.co.in/hiring/generateWebhook/JAVA";

    private static final int MAX_RETRIES = 3;

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                Map<String, String> requestBody = new HashMap<>();
                requestBody.put("name",  name);
                requestBody.put("regNo", regNo);
                requestBody.put("email", email);

                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);

                ResponseEntity<String> response = restTemplate.postForEntity(
                    GENERATE_URL, new HttpEntity<>(requestBody, headers), String.class
                );

                ObjectMapper mapper = new ObjectMapper();
                JsonNode root = mapper.readTree(response.getBody());

                String webhookUrl  = root.get("webhook").asText();
                String accessToken = root.get("accessToken").asText();

                String digits  = regNo.replaceAll("[^0-9]", "");
                int lastTwo    = Integer.parseInt(digits.substring(digits.length() - 2));
                String sqlQuery = (lastTwo % 2 != 0) ? getQuestion1SQL() : getQuestion2SQL();

                HttpHeaders submitHeaders = new HttpHeaders();
                submitHeaders.setContentType(MediaType.APPLICATION_JSON);
                submitHeaders.set("Authorization", accessToken);

                Map<String, String> submitBody = new HashMap<>();
                submitBody.put("finalQuery", sqlQuery);

                ResponseEntity<String> submitResponse = restTemplate.postForEntity(
                    webhookUrl, new HttpEntity<>(submitBody, submitHeaders), String.class
                );

                log.info("Submit Response: {}", submitResponse.getBody());
                return;

            } catch (HttpClientErrorException e) {
                log.error("Client error on attempt {}: {} - {}", attempt, e.getStatusCode(), e.getResponseBodyAsString());
                break;
            } catch (HttpServerErrorException e) {
                log.error("Server error on attempt {}: {} - {}", attempt, e.getStatusCode(), e.getResponseBodyAsString());
                if (attempt < MAX_RETRIES) log.info("Retrying... ({}/{})", attempt, MAX_RETRIES);
            } catch (Exception e) {
                log.error("Unexpected error on attempt {}: {}", attempt, e.getMessage());
                if (attempt < MAX_RETRIES) log.info("Retrying... ({}/{})", attempt, MAX_RETRIES);
            }
        }
        log.error("All {} attempts failed. Could not submit answer.", MAX_RETRIES);
    }

    private String getQuestion1SQL() {
        return "SELECT MAX(salary) AS second_highest_salary " +
               "FROM employees " +
               "WHERE salary < (SELECT MAX(salary) FROM employees)";
    }

    private String getQuestion2SQL() {
        return "SELECT e1.EMP_ID, e1.FIRST_NAME, e1.LAST_NAME, d.DEPARTMENT_NAME, " +
               "COUNT(e2.EMP_ID) AS YOUNGER_EMPLOYEES_COUNT " +
               "FROM EMPLOYEE e1 " +
               "JOIN DEPARTMENT d ON e1.DEPARTMENT = d.DEPARTMENT_ID " +
               "LEFT JOIN EMPLOYEE e2 ON e1.DEPARTMENT = e2.DEPARTMENT AND e2.DOB > e1.DOB " +
               "GROUP BY e1.EMP_ID, e1.FIRST_NAME, e1.LAST_NAME, d.DEPARTMENT_NAME " +
               "ORDER BY e1.EMP_ID DESC";
    }
}
