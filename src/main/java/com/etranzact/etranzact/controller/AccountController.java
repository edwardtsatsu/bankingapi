package com.etranzact.etranzact.controller;

import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.dto.request.SetPinRequest;
import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.dto.response.ApiResponse;
import com.etranzact.etranzact.dto.response.TransactionResponse;
import com.etranzact.etranzact.exception.InvalidOperationException;
import com.etranzact.etranzact.service.AccountService;
import com.etranzact.etranzact.service.ServiceContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import com.etranzact.etranzact.dto.response.PagedResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Accounts", description = "Account management and transactions")
public class AccountController {

    private static final int IDEMPOTENCY_KEY_MAX_LENGTH = 64;

    private final AccountService accountService;

    @PostMapping("/pin")
    @Operation(summary = "Set or update the transaction PIN")
    public ResponseEntity<ApiResponse<Void>> setPin(
            @Valid @RequestBody SetPinRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        accountService.setTransactionPin(request, ServiceContext.of(userDetails.getUsername()));
        return ResponseEntity.ok(ApiResponse.success("Transaction PIN updated successfully", null));
    }

    @PostMapping
    @Operation(summary = "Create a new bank account")
    public ResponseEntity<ApiResponse<AccountResponse>> createAccount(
            @Valid @RequestBody CreateAccountRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        AccountResponse response = accountService.createAccount(request, ServiceContext.of(userDetails.getUsername()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Account created successfully", response));
    }

    @GetMapping
    @Operation(summary = "Get all accounts for the authenticated customer")
    public ResponseEntity<ApiResponse<List<AccountResponse>>> getAccounts(
            @AuthenticationPrincipal UserDetails userDetails) {
        List<AccountResponse> accounts = accountService.getAccounts(ServiceContext.of(userDetails.getUsername()));
        return ResponseEntity.ok(ApiResponse.success(accounts));
    }

    @GetMapping("/{accountId}")
    @Operation(summary = "Get account details and current balance")
    public ResponseEntity<ApiResponse<AccountResponse>> getAccount(
            @PathVariable UUID accountId,
            @AuthenticationPrincipal UserDetails userDetails) {
        AccountResponse account = accountService.getAccount(accountId, ServiceContext.of(userDetails.getUsername()));
        return ResponseEntity.ok(ApiResponse.success(account));
    }

    @PostMapping("/{accountId}/deposit")
    @Operation(summary = "Deposit funds into an account")
    public ResponseEntity<ApiResponse<AccountResponse>> deposit(
            @PathVariable UUID accountId,
            @Valid @RequestBody DepositRequest request,
            @RequestHeader(value = "Idempotency-Key") String idempotencyKey,
            @AuthenticationPrincipal UserDetails userDetails) {
        validateIdempotencyKey(idempotencyKey);
        AccountResponse account = accountService.deposit(
                accountId, request, ServiceContext.of(userDetails.getUsername()), idempotencyKey);
        return ResponseEntity.ok(ApiResponse.success("Deposit successful", account));
    }

    @PostMapping("/{accountId}/withdraw")
    @Operation(summary = "Withdraw funds from an account")
    public ResponseEntity<ApiResponse<AccountResponse>> withdraw(
            @PathVariable UUID accountId,
            @Valid @RequestBody WithdrawalRequest request,
            @RequestHeader(value = "Idempotency-Key") String idempotencyKey,
            @AuthenticationPrincipal UserDetails userDetails) {
        validateIdempotencyKey(idempotencyKey);
        AccountResponse account = accountService.withdraw(
                accountId, request, ServiceContext.of(userDetails.getUsername()), idempotencyKey);
        return ResponseEntity.ok(ApiResponse.success("Withdrawal successful", account));
    }

    @PostMapping("/{accountId}/transfer")
    @Operation(summary = "Transfer funds to another account")
    public ResponseEntity<ApiResponse<AccountResponse>> transfer(
            @PathVariable UUID accountId,
            @Valid @RequestBody TransferRequest request,
            @RequestHeader(value = "Idempotency-Key") String idempotencyKey,
            @AuthenticationPrincipal UserDetails userDetails) {
        validateIdempotencyKey(idempotencyKey);
        AccountResponse account = accountService.transfer(
                accountId, request, ServiceContext.of(userDetails.getUsername()), idempotencyKey);
        return ResponseEntity.ok(ApiResponse.success("Transfer successful", account));
    }

    @DeleteMapping("/{accountId}")
    @Operation(summary = "Close an account (balance must be zero)")
    public ResponseEntity<ApiResponse<AccountResponse>> closeAccount(
            @PathVariable UUID accountId,
            @AuthenticationPrincipal UserDetails userDetails) {
        AccountResponse account = accountService.closeAccount(accountId, ServiceContext.of(userDetails.getUsername()));
        return ResponseEntity.ok(ApiResponse.success("Account closed successfully", account));
    }

    private static final Set<String> TRANSACTION_SORT_FIELDS =
            Set.of("createdAt", "amount", "type", "reference");

    @GetMapping("/{accountId}/transactions")
    @Operation(summary = "Get paginated transaction history for an account")
    public ResponseEntity<ApiResponse<PagedResponse<TransactionResponse>>> getTransactions(
            @PathVariable UUID accountId,
            @AuthenticationPrincipal UserDetails userDetails,
            @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Pageable safe = sanitize(pageable);
        Page<TransactionResponse> transactions = accountService.getTransactionHistory(
                accountId, ServiceContext.of(userDetails.getUsername()), safe);
        return ResponseEntity.ok(ApiResponse.success(PagedResponse.of(transactions)));
    }

    private Pageable sanitize(Pageable pageable) {
        List<Sort.Order> valid = pageable.getSort().stream()
                .filter(o -> TRANSACTION_SORT_FIELDS.contains(o.getProperty()))
                .toList();
        Sort sort = valid.isEmpty()
                ? Sort.by(Sort.Direction.DESC, "createdAt")
                : Sort.by(valid);
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    private void validateIdempotencyKey(String key) {
        if (!StringUtils.hasText(key)) {
            throw new InvalidOperationException("Idempotency-Key header is required");
        }
        if (key.length() > IDEMPOTENCY_KEY_MAX_LENGTH) {
            throw new InvalidOperationException(
                    "Idempotency-Key must not exceed " + IDEMPOTENCY_KEY_MAX_LENGTH + " characters");
        }
    }
}
