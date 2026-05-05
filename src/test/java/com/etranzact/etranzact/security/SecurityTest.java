package com.etranzact.etranzact.security;

import com.etranzact.etranzact.domain.enums.AccountType;
import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.dto.request.RegisterRequest;
import com.etranzact.etranzact.dto.request.SetPinRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class SecurityTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    private String ownerToken;
    private String otherToken;
    private String accountId;

    @BeforeEach
    void setUp() throws Exception {
        ownerToken = registerAndGetToken("owner_" + System.currentTimeMillis() + "@test.com");
        otherToken = registerAndGetToken("other_" + System.currentTimeMillis() + "@test.com");

        SetPinRequest pin = new SetPinRequest();
        pin.setPin("1234");
        pin.setConfirmPin("1234");
        // Both users need a PIN so the security checks reach the ownership verification
        mockMvc.perform(post("/api/v1/accounts/pin")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(pin)));
        mockMvc.perform(post("/api/v1/accounts/pin")
                .header("Authorization", "Bearer " + otherToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(pin)));

        CreateAccountRequest acct = new CreateAccountRequest();
        acct.setAccountType(AccountType.SAVINGS);
        acct.setInitialDeposit(new BigDecimal("500.00"));

        MvcResult result = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(acct)))
                .andReturn();
        accountId = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asText();
    }

    // ── Authentication ────────────────────────────────────────────────────────

    @Test
    void noToken_getAccounts_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/accounts"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void noToken_getAccount_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/accounts/" + accountId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void noToken_deposit_returns401() throws Exception {
        DepositRequest req = new DepositRequest();
        req.setAmount(new BigDecimal("100.00"));
        req.setDescription("Test");
        req.setPin("1234");

        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void noToken_closeAccount_returns401() throws Exception {
        mockMvc.perform(delete("/api/v1/accounts/" + accountId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/accounts")
                        .header("Authorization", "Bearer not.a.valid.jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void malformedAuthHeader_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/accounts")
                        .header("Authorization", "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenWithoutBearerPrefix_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/accounts")
                        .header("Authorization", ownerToken))
                .andExpect(status().isUnauthorized());
    }

    // ── Authorisation ─────────────────────────────────────────────────────────

    @Test
    void otherCustomer_getAccount_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/accounts/" + accountId)
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void otherCustomer_deposit_returns403() throws Exception {
        DepositRequest req = new DepositRequest();
        req.setAmount(new BigDecimal("100.00"));
        req.setDescription("Sneaky deposit");
        req.setPin("1234");

        mockMvc.perform(post("/api/v1/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + otherToken)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void otherCustomer_closeAccount_returns403() throws Exception {
        mockMvc.perform(delete("/api/v1/accounts/" + accountId)
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));
    }

    // ── Public endpoints remain open ──────────────────────────────────────────

    @Test
    void authEndpoints_arePublic() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@test.com\",\"password\":\"Password1!\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private String registerAndGetToken(String email) throws Exception {
        RegisterRequest req = new RegisterRequest();
        req.setFirstName("Test");
        req.setLastName("User");
        req.setEmail(email);
        req.setPassword("Password1!");

        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("token").asText();
    }
}
