package com.etranzact.etranzact.command;

import com.etranzact.etranzact.audit.Audited;
import com.etranzact.etranzact.domain.entity.Account;
import com.etranzact.etranzact.domain.entity.IdempotencyKey;
import com.etranzact.etranzact.domain.entity.Transaction;
import com.etranzact.etranzact.domain.enums.AccountStatus;
import com.etranzact.etranzact.domain.enums.TransactionType;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.exception.*;
import com.etranzact.etranzact.infrastructure.cache.IdempotencyCache;
import com.etranzact.etranzact.mapper.AccountMapper;
import com.etranzact.etranzact.repository.AccountRepository;
import com.etranzact.etranzact.repository.IdempotencyKeyRepository;
import com.etranzact.etranzact.repository.TransactionRepository;
import com.etranzact.etranzact.util.CurrencyUtils;
import com.etranzact.etranzact.util.ReferenceGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class TransactionCommandHandler {

    private static final int IDEMPOTENCY_KEY_TTL_DAYS = 1;

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final IdempotencyCache idempotencyCache;
    private final AccountMapper accountMapper;

    @Transactional
    @Audited(action = "DEPOSIT")
    public AccountResponse handle(DepositCommand cmd) {
        if (isAlreadyProcessed(cmd.idempotencyKey(), cmd.context().userEmail())) {
            log.info("Idempotent deposit request for key {}", cmd.idempotencyKey());
            return accountMapper.toAccountResponse(requireAccount(cmd.accountId()));
        }

        Account account = requireLockedAccount(cmd.accountId());
        verifyOwnership(account, cmd.context().userEmail());
        verifyActive(account);

        Long amountMinor = CurrencyUtils.toMinorUnits(cmd.request().getAmount(), account.getCurrency());
        Long newBalance = account.getBalance() + amountMinor;
        account.setBalance(newBalance);
        accountRepository.save(account);

        String reference = ReferenceGenerator.transactionReference();
        transactionRepository.save(Transaction.builder()
                .account(account).type(TransactionType.DEPOSIT)
                .amount(amountMinor).balanceAfter(newBalance)
                .currency(account.getCurrency()).reference(reference)
                .description(cmd.request().getDescription()).build());

        markProcessed(cmd.idempotencyKey(), cmd.context().userEmail(), reference);
        log.info("Deposited {} {} to account {}", cmd.request().getAmount(), account.getCurrency(),
                account.getAccountNumber());
        return accountMapper.toAccountResponse(account);
    }

    @Transactional
    @Audited(action = "WITHDRAWAL")
    public AccountResponse handle(WithdrawCommand cmd) {
        if (isAlreadyProcessed(cmd.idempotencyKey(), cmd.context().userEmail())) {
            log.info("Idempotent withdrawal request for key {}", cmd.idempotencyKey());
            return accountMapper.toAccountResponse(requireAccount(cmd.accountId()));
        }

        Account account = requireLockedAccount(cmd.accountId());
        verifyOwnership(account, cmd.context().userEmail());
        verifyActive(account);

        Long amountMinor = CurrencyUtils.toMinorUnits(cmd.request().getAmount(), account.getCurrency());
        if (account.getBalance() < amountMinor) {
            throw new InsufficientFundsException();
        }

        Long newBalance = account.getBalance() - amountMinor;
        account.setBalance(newBalance);
        accountRepository.save(account);

        String reference = ReferenceGenerator.transactionReference();
        transactionRepository.save(Transaction.builder()
                .account(account).type(TransactionType.WITHDRAWAL)
                .amount(amountMinor).balanceAfter(newBalance)
                .currency(account.getCurrency()).reference(reference)
                .description(cmd.request().getDescription()).build());

        markProcessed(cmd.idempotencyKey(), cmd.context().userEmail(), reference);
        log.info("Withdrew {} {} from account {}", cmd.request().getAmount(), account.getCurrency(),
                account.getAccountNumber());
        return accountMapper.toAccountResponse(account);
    }

    @Transactional
    @Audited(action = "TRANSFER")
    public AccountResponse handle(TransferCommand cmd) {
        if (isAlreadyProcessed(cmd.idempotencyKey(), cmd.context().userEmail())) {
            log.info("Idempotent transfer request for key {}", cmd.idempotencyKey());
            return accountMapper.toAccountResponse(requireAccount(cmd.fromAccountId()));
        }

        Account toAccountRef = accountRepository.findByAccountNumber(cmd.request().getToAccountNumber())
                .orElseThrow(() -> new InvalidOperationException(
                        "Destination account not found"));

        if (cmd.fromAccountId().equals(toAccountRef.getId())) {
            throw new InvalidOperationException("Cannot transfer to the same account");
        }

        Account[] locked = acquireLocksInOrder(cmd.fromAccountId(), toAccountRef.getId());
        Account fromAccount = cmd.fromAccountId().equals(locked[0].getId()) ? locked[0] : locked[1];
        Account toAccount   = cmd.fromAccountId().equals(locked[0].getId()) ? locked[1] : locked[0];

        verifyOwnership(fromAccount, cmd.context().userEmail());
        verifyActive(fromAccount);
        verifyActive(toAccount);

        if (!fromAccount.getCurrency().equals(toAccount.getCurrency())) {
            throw new InvalidOperationException(
                    "Cross-currency transfers are not supported. Source: " + fromAccount.getCurrency()
                    + ", destination: " + toAccount.getCurrency());
        }

        Long amountMinor = CurrencyUtils.toMinorUnits(cmd.request().getAmount(), fromAccount.getCurrency());
        if (fromAccount.getBalance() < amountMinor) {
            throw new InsufficientFundsException();
        }

        String transferRef = applyTransfer(fromAccount, toAccount, amountMinor, cmd.request().getDescription());
        markProcessed(cmd.idempotencyKey(), cmd.context().userEmail(), transferRef);
        log.info("Transfer {} from {} to {} (ref: {})",
                cmd.request().getAmount(), fromAccount.getAccountNumber(), toAccount.getAccountNumber(), transferRef);
        return accountMapper.toAccountResponse(fromAccount);
    }
    private Account[] acquireLocksInOrder(UUID firstId, UUID secondId) {
        int cmp = firstId.compareTo(secondId);
        UUID lowId  = cmp < 0 ? firstId  : secondId;
        UUID highId = cmp < 0 ? secondId : firstId;
        return new Account[]{requireLockedAccount(lowId), requireLockedAccount(highId)};
    }

    private String applyTransfer(Account from, Account to, Long amountMinor, String description) {
        String transferRef = ReferenceGenerator.transactionReference();

        Long fromNewBalance = from.getBalance() - amountMinor;
        from.setBalance(fromNewBalance);
        accountRepository.save(from);

        Long toNewBalance = to.getBalance() + amountMinor;
        to.setBalance(toNewBalance);
        accountRepository.save(to);

        transactionRepository.save(Transaction.builder()
                .account(from).type(TransactionType.TRANSFER_DEBIT)
                .amount(amountMinor).balanceAfter(fromNewBalance)
                .currency(from.getCurrency()).reference(ReferenceGenerator.transactionReference())
                .transferReference(transferRef).description(description).build());

        transactionRepository.save(Transaction.builder()
                .account(to).type(TransactionType.TRANSFER_CREDIT)
                .amount(amountMinor).balanceAfter(toNewBalance)
                .currency(to.getCurrency()).reference(ReferenceGenerator.transactionReference())
                .transferReference(transferRef).description(description).build());

        return transferRef;
    }

    private boolean isAlreadyProcessed(String idempotencyKey, String userEmail) {
        if (!StringUtils.hasText(idempotencyKey)) return false;
        if (idempotencyCache.isProcessed(idempotencyKey, userEmail)) return true;
        boolean inDb = idempotencyKeyRepository
                .findByIdempotencyKeyAndCustomerEmail(idempotencyKey, userEmail)
                .filter(k -> k.getExpiresAt().isAfter(LocalDateTime.now()))
                .isPresent();
        if (inDb) idempotencyCache.markProcessed(idempotencyKey, userEmail);
        return inDb;
    }

    private void markProcessed(String idempotencyKey, String userEmail, String transactionReference) {
        if (!StringUtils.hasText(idempotencyKey)) return;
        idempotencyKeyRepository.save(IdempotencyKey.builder()
                .idempotencyKey(idempotencyKey)
                .customerEmail(userEmail)
                .transactionReference(transactionReference)
                .expiresAt(LocalDateTime.now().plusDays(IDEMPOTENCY_KEY_TTL_DAYS))
                .build());
        idempotencyCache.markProcessed(idempotencyKey, userEmail);
    }

    private Account requireAccount(UUID accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    private Account requireLockedAccount(UUID accountId) {
        return accountRepository.findByIdWithLock(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    private void verifyOwnership(Account account, String userEmail) {
        if (!account.getCustomer().getEmail().equals(userEmail)) {
            throw new UnauthorizedAccountAccessException();
        }
    }

    private void verifyActive(Account account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountClosedException(account.getAccountNumber());
        }
    }
}
