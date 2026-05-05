package com.etranzact.etranzact.controller;

import com.etranzact.etranzact.domain.enums.AccountType;
import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.dto.request.RegisterRequest;
import com.etranzact.etranzact.dto.request.SetPinRequest;
import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class AccountControllerTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    private String jwtToken;
    private String accountId;

    @BeforeEach
    void setUp() throws Exception {
        RegisterRequest registerRequest = new RegisterRequest();
        registerRequest.setFirstName("Test");
        registerRequest.setLastName("User");
        registerRequest.setEmail("test_" + System.currentTimeMillis() + "@example.com");
        registerRequest.setPassword("Password1!");

        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        String response = result.getResponse().getContentAsString();
        jwtToken = objectMapper.readTree(response).path("data").path("token").asText();

        SetPinRequest pinRequest = new SetPinRequest();
        pinRequest.setPin("1234");
        pinRequest.setConfirmPin("1234");
        mockMvc.perform(post("/api/v1/accounts/pin")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(pinRequest)))
                .andExpect(status().isOk());

        CreateAccountRequest accountRequest = new CreateAccountRequest();
        accountRequest.setAccountType(AccountType.SAVINGS);
        accountRequest.setInitialDeposit(new BigDecimal("1000.00"));

        MvcResult accountResult = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(accountRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        String accountResponse = accountResult.getResponse().getContentAsString();
        accountId = objectMapper.readTree(accountResponse).path("data").path("id").asText();
    }

    // ── Happy paths ───────────────────────────────────────────────────────────

    @Test
    void deposit_success() throws Exception {
        DepositRequest request = new DepositRequest();
        request.setAmount(new BigDecimal("500.00"));
        request.setDescription("Test deposit");
        request.setPin("1234");

        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + jwtToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.balance").value(1500.0));
    }

    @Test
    void withdraw_success() throws Exception {
        WithdrawalRequest request = new WithdrawalRequest();
        request.setAmount(new BigDecimal("200.00"));
        request.setDescription("Test withdrawal");
        request.setPin("1234");

        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/withdraw")
                        .header("Authorization", "Bearer " + jwtToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.balance").value(800.0));
    }

    @Test
    void transfer_success() throws Exception {
        // Create a second account for the same user to receive the transfer
        CreateAccountRequest secondAccount = new CreateAccountRequest();
        secondAccount.setAccountType(AccountType.SAVINGS);
        secondAccount.setInitialDeposit(new BigDecimal("0.00"));

        MvcResult secondResult = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(secondAccount)))
                .andExpect(status().isCreated())
                .andReturn();
        String toAccountNumber = objectMapper.readTree(secondResult.getResponse().getContentAsString())
                .path("data").path("accountNumber").asText();

        TransferRequest request = new TransferRequest();
        request.setToAccountNumber(toAccountNumber);
        request.setAmount(new BigDecimal("300.00"));
        request.setDescription("Test transfer");
        request.setPin("1234");

        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/transfer")
                        .header("Authorization", "Bearer " + jwtToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.balance").value(700.0));
    }

    @Test
    void getAccount_success() throws Exception {
        mockMvc.perform(get("/api/v1/accounts/" + accountId)
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(accountId))
                .andExpect(jsonPath("$.data.balance").value(1000.0))
                .andExpect(jsonPath("$.data.currency").value("GHS"));
    }

    @Test
    void getAccounts_returnsList() throws Exception {
        mockMvc.perform(get("/api/v1/accounts")
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].id").exists());
    }

    @Test
    void getTransactions_success() throws Exception {
        mockMvc.perform(get("/api/v1/accounts/" + accountId + "/transactions")
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.meta.page").exists())
                .andExpect(jsonPath("$.data.meta.totalElements").exists())
                .andExpect(jsonPath("$.data.meta.hasNext").exists())
                .andExpect(jsonPath("$.data.meta.hasPrevious").exists());
    }

    @Test
    void closeAccount_success() throws Exception {
        // Create a zero-balance account to close
        CreateAccountRequest zeroBalance = new CreateAccountRequest();
        zeroBalance.setAccountType(AccountType.SAVINGS);
        zeroBalance.setInitialDeposit(new BigDecimal("0.00"));

        MvcResult result = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(zeroBalance)))
                .andExpect(status().isCreated())
                .andReturn();
        String closableId = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(delete("/api/v1/accounts/" + closableId)
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("CLOSED"));
    }

    // ── Failure paths ─────────────────────────────────────────────────────────

    @Test
    void withdraw_insufficientFunds_returns422() throws Exception {
        WithdrawalRequest request = new WithdrawalRequest();
        request.setAmount(new BigDecimal("9999.00"));
        request.setDescription("Too much");
        request.setPin("1234");

        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/withdraw")
                        .header("Authorization", "Bearer " + jwtToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Insufficient funds"));
    }

    @Test
    void deposit_missingIdempotencyKey_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"description\":\"Test\",\"pin\":\"1234\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deposit_missingPin_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"description\":\"Test\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.pin").exists());
    }

    @Test
    void deposit_invalidAmount_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":0,\"description\":\"Test\",\"pin\":\"1234\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    void createAccount_missingAccountType_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"initialDeposit\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.accountType").exists());
    }

    @Test
    void getAccount_notFound_returns404() throws Exception {
        mockMvc.perform(get("/api/v1/accounts/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }

    // ── Idempotency ───────────────────────────────────────────────────────────

    @Test
    void deposit_withIdempotencyKey_processedOnce() throws Exception {
        DepositRequest request = new DepositRequest();
        request.setAmount(new BigDecimal("100.00"));
        request.setDescription("Idempotent deposit");
        request.setPin("1234");

        // First request: balance goes from 1000 → 1100
        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + jwtToken)
                        .header("Idempotency-Key", "unique-key-abc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(1100.0));

        // Second request with same key: balance must remain 1100
        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + jwtToken)
                        .header("Idempotency-Key", "unique-key-abc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(1100.0));
    }
}
