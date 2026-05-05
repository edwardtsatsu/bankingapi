package com.etranzact.etranzact.concurrency;

import com.etranzact.etranzact.domain.enums.AccountType;
import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.RegisterRequest;
import com.etranzact.etranzact.dto.request.SetPinRequest;
import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@Testcontainers
@ActiveProfiles("test")
class ConcurrencyTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired private TestRestTemplate restTemplate;

    private String jwtToken;
    private String accountId;
    private String accountNumber;

    @BeforeEach
    void setUp() throws Exception {
        String email = "concurrent_" + System.currentTimeMillis() + "@test.com";

        RegisterRequest reg = new RegisterRequest();
        reg.setFirstName("Concurrent");
        reg.setLastName("Tester");
        reg.setEmail(email);
        reg.setPassword("Password1!");

        ResponseEntity<Map> authResp = restTemplate.postForEntity("/api/v1/auth/register", json(reg), Map.class);
        assertThat(authResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        jwtToken = (String) ((Map<?, ?>) authResp.getBody().get("data")).get("token");

        SetPinRequest pin = new SetPinRequest();
        pin.setPin("1234");
        pin.setConfirmPin("1234");
        restTemplate.exchange("/api/v1/accounts/pin", HttpMethod.POST, json(pin, jwtToken), Map.class);

        CreateAccountRequest acct = new CreateAccountRequest();
        acct.setAccountType(AccountType.SAVINGS);
        acct.setInitialDeposit(new BigDecimal("50.00"));

        ResponseEntity<Map> acctResp = restTemplate.exchange(
                "/api/v1/accounts", HttpMethod.POST, json(acct, jwtToken), Map.class);
        assertThat(acctResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<?, ?> data = (Map<?, ?>) acctResp.getBody().get("data");
        accountId = (String) data.get("id");
        accountNumber = (String) data.get("accountNumber");
    }

    /**
     * Fire 10 concurrent withdrawal requests each of GHS 10.00 against a GHS 50.00 account.
     * Only 5 can succeed. The balance must end at 0.00 — never negative.
     */
    @Test
    void concurrentWithdrawals_preventDoublespend() throws Exception {
        int threads = 10;
        BigDecimal withdrawAmount = new BigDecimal("10.00");

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                WithdrawalRequest req = new WithdrawalRequest();
                req.setAmount(withdrawAmount);
                req.setDescription("Concurrent withdrawal");
                req.setPin("1234");

                ready.countDown();
                try { start.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }

                ResponseEntity<Map> resp = restTemplate.exchange(
                        "/api/v1/accounts/" + accountId + "/withdraw",
                        HttpMethod.POST, jsonWithKey(req, jwtToken), Map.class);

                if (resp.getStatusCode() == HttpStatus.OK) {
                    successes.incrementAndGet();
                } else {
                    failures.incrementAndGet();
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) f.get();
        executor.shutdown();

        assertThat(successes.get()).isEqualTo(5);
        assertThat(failures.get()).isEqualTo(5);

        ResponseEntity<Map> finalState = restTemplate.exchange(
                "/api/v1/accounts/" + accountId, HttpMethod.GET, bearer(jwtToken), Map.class);
        assert finalState.getBody() != null;
        BigDecimal finalBalance = new BigDecimal(((Map<?, ?>) finalState.getBody().get("data")).get("balance").toString());
        assertThat(finalBalance).isEqualByComparingTo(BigDecimal.ZERO);
    }

    /**
     * Two concurrent transfers from the same account; only one amount is available.
     * Exactly one must succeed and the other must be rejected.
     */
    @Test
    void concurrentTransfers_onlyOneSucceeds() throws Exception {
        // Create two destination accounts
        String toAccount1 = createAccount();
        String toAccount2 = createAccount();

        // Account has GHS 50.00; each transfer asks for GHS 40.00 — only one can fit
        int threads = 2;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures = new AtomicInteger(0);

        String[] destinations = {toAccount1, toAccount2};
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final String destination = destinations[i];
            futures.add(executor.submit(() -> {
                TransferRequest req = new TransferRequest();
                req.setToAccountNumber(destination);
                req.setAmount(new BigDecimal("40.00"));
                req.setDescription("Race transfer");
                req.setPin("1234");

                ready.countDown();
                try { start.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }

                ResponseEntity<Map> resp = restTemplate.exchange(
                        "/api/v1/accounts/" + accountId + "/transfer",
                        HttpMethod.POST, jsonWithKey(req, jwtToken), Map.class);

                if (resp.getStatusCode() == HttpStatus.OK) {
                    successes.incrementAndGet();
                } else {
                    failures.incrementAndGet();
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) f.get();
        executor.shutdown();

        assertThat(successes.get()).isEqualTo(1);
        assertThat(failures.get()).isEqualTo(1);

        ResponseEntity<Map> finalState = restTemplate.exchange(
                "/api/v1/accounts/" + accountId, HttpMethod.GET, bearer(jwtToken), Map.class);
        BigDecimal finalBalance = new BigDecimal(((Map<?, ?>) finalState.getBody().get("data")).get("balance").toString());
        assertThat(finalBalance).isEqualByComparingTo(new BigDecimal("10.00"));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private String createAccount() {
        CreateAccountRequest req = new CreateAccountRequest();
        req.setAccountType(AccountType.SAVINGS);
        req.setInitialDeposit(BigDecimal.ZERO);
        ResponseEntity<Map> resp = restTemplate.exchange(
                "/api/v1/accounts", HttpMethod.POST, json(req, jwtToken), Map.class);
        assert resp.getBody() != null;
        return (String) ((Map<?, ?>) resp.getBody().get("data")).get("accountNumber");
    }

    private <T> HttpEntity<T> json(T body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }

    private <T> HttpEntity<T> json(T body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return new HttpEntity<>(body, headers);
    }

    private <T> HttpEntity<T> jsonWithKey(T body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        return new HttpEntity<>(body, headers);
    }

    private HttpEntity<Void> bearer(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return new HttpEntity<>(headers);
    }
}
