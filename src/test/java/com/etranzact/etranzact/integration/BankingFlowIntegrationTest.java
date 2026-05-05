package com.etranzact.etranzact.integration;

import com.etranzact.etranzact.domain.enums.AccountType;
import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.dto.request.LoginRequest;
import com.etranzact.etranzact.dto.request.RefreshTokenRequest;
import com.etranzact.etranzact.dto.request.RegisterRequest;
import com.etranzact.etranzact.dto.request.SetPinRequest;
import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end flow tests — each test exercises a complete user journey
 * through the full application stack (HTTP → service → database).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class BankingFlowIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    // ── Flow 1: Registration → login → token refresh ──────────────────────────

    @Test
    void authLifecycle_registerLoginRefresh() throws Exception {
        String email = "lifecycle_" + System.currentTimeMillis() + "@test.com";

        // Register
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest(email))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty());

        // Login — this rotates the refresh token, so we must use the one returned here
        LoginRequest login = new LoginRequest();
        login.setEmail(email);
        login.setPassword("Password1!");

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andReturn();

        String loginToken = json(loginResult).path("data").path("token").asText();
        assertThat(loginToken).isNotBlank();

        // Refresh using the token returned by login (registration token was revoked on login)
        String refreshToken = json(loginResult).path("data").path("refreshToken").asText();
        RefreshTokenRequest refresh = new RefreshTokenRequest();
        refresh.setRefreshToken(refreshToken);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(refresh)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty());
    }

    // ── Flow 2: Account lifecycle (create → deposit → withdraw → close) ───────

    @Test
    void accountLifecycle_createDepositWithdrawClose() throws Exception {
        String token = registerAndGetToken("alc_" + System.currentTimeMillis() + "@test.com");
        setPin(token, "9999");

        // Create account with GHS 200 initial deposit
        String accountId = createAccount(token, AccountType.SAVINGS, new BigDecimal("200.00"));

        // Deposit GHS 100 → balance should be 300
        deposit(token, accountId, "100.00", "9999")
                .andExpect(jsonPath("$.data.balance").value(300.0));

        // Withdraw GHS 300 → balance should be 0
        withdraw(token, accountId, "300.00", "9999")
                .andExpect(jsonPath("$.data.balance").value(0.0));

        // Close the zero-balance account
        mockMvc.perform(delete("/api/v1/accounts/" + accountId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));

        // Account should not be usable after closing
        deposit(token, accountId, "50.00", "9999")
                .andExpect(status().isUnprocessableContent());
    }

    // ── Flow 3: Peer-to-peer transfer between two customers ───────────────────

    @Test
    void transfer_betweenTwoCustomers_updatesBalancesCorrectly() throws Exception {
        String aliceToken = registerAndGetToken("alice_" + System.currentTimeMillis() + "@test.com");
        String bobToken   = registerAndGetToken("bob_"   + System.currentTimeMillis() + "@test.com");

        setPin(aliceToken, "1111");
        setPin(bobToken,   "2222");

        String aliceAccountId     = createAccount(aliceToken, AccountType.SAVINGS, new BigDecimal("500.00"));
        String bobAccountId       = createAccount(bobToken,   AccountType.SAVINGS, new BigDecimal("100.00"));
        String bobAccountNumber   = getAccountNumber(bobToken, bobAccountId);

        // Alice transfers GHS 200 to Bob
        TransferRequest req = new TransferRequest();
        req.setToAccountNumber(bobAccountNumber);
        req.setAmount(new BigDecimal("200.00"));
        req.setDescription("Payment");
        req.setPin("1111");

        mockMvc.perform(post("/api/v1/accounts/" + aliceAccountId + "/transfer")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(300.0));

        // Bob's balance must reflect the credit
        mockMvc.perform(get("/api/v1/accounts/" + bobAccountId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(300.0));
    }

    // ── Flow 4: Transactions are recorded and visible ─────────────────────────

    @Test
    void transactions_areRecordedAfterOperations() throws Exception {
        String token = registerAndGetToken("tx_" + System.currentTimeMillis() + "@test.com");
        setPin(token, "5678");

        String accountId = createAccount(token, AccountType.SAVINGS, new BigDecimal("0.00"));

        deposit(token, accountId, "100.00", "5678");
        withdraw(token, accountId, "40.00", "5678");

        mockMvc.perform(get("/api/v1/accounts/" + accountId + "/transactions")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.meta.totalElements").value(2));
    }

    // ── Flow 5: Idempotent deposit replays return the cached result ───────────

    @Test
    void idempotentDeposit_replayReturnsSameBalance() throws Exception {
        String token = registerAndGetToken("idem_" + System.currentTimeMillis() + "@test.com");
        setPin(token, "4321");

        // Zero initial deposit so the only transaction is the idempotent deposit
        String accountId = createAccount(token, AccountType.SAVINGS, new BigDecimal("0.00"));

        DepositRequest req = new DepositRequest();
        req.setAmount(new BigDecimal("50.00"));
        req.setDescription("Idempotent");
        req.setPin("4321");

        // First call: balance 0 → 50
        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "flow-idem-key-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(50.0));

        // Replay with same key: balance must stay 50
        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "flow-idem-key-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(50.0));

        // Only one transaction recorded (the idempotent key blocked the second write)
        mockMvc.perform(get("/api/v1/accounts/" + accountId + "/transactions")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.meta.totalElements").value(1));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private String registerAndGetToken(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest(email))))
                .andReturn();
        return json(result).path("data").path("token").asText();
    }

    private void setPin(String token, String pin) throws Exception {
        SetPinRequest req = new SetPinRequest();
        req.setPin(pin);
        req.setConfirmPin(pin);
        mockMvc.perform(post("/api/v1/accounts/pin")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)));
    }

    private String createAccount(String token, AccountType type, BigDecimal initialDeposit) throws Exception {
        CreateAccountRequest req = new CreateAccountRequest();
        req.setAccountType(type);
        req.setInitialDeposit(initialDeposit);

        MvcResult result = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andReturn();
        return json(result).path("data").path("id").asText();
    }

    private String getAccountNumber(String token, String accountId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/accounts/" + accountId)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        return json(result).path("data").path("accountNumber").asText();
    }

    private org.springframework.test.web.servlet.ResultActions deposit(
            String token, String accountId, String amount, String pin) throws Exception {
        DepositRequest req = new DepositRequest();
        req.setAmount(new BigDecimal(amount));
        req.setDescription("Test deposit");
        req.setPin(pin);

        return mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)));
    }

    private org.springframework.test.web.servlet.ResultActions withdraw(
            String token, String accountId, String amount, String pin) throws Exception {
        WithdrawalRequest req = new WithdrawalRequest();
        req.setAmount(new BigDecimal(amount));
        req.setDescription("Test withdrawal");
        req.setPin(pin);

        return mockMvc.perform(post("/api/v1/accounts/" + accountId + "/withdraw")
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)));
    }

    private RegisterRequest registerRequest(String email) {
        RegisterRequest req = new RegisterRequest();
        req.setFirstName("Test");
        req.setLastName("User");
        req.setEmail(email);
        req.setPassword("Password1!");
        return req;
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
