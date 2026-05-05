package com.etranzact.etranzact.domain.specification;

import com.etranzact.etranzact.domain.entity.Account;
import org.springframework.data.jpa.domain.Specification;

import java.util.UUID;

public final class AccountSpecifications {

    private AccountSpecifications() {}

    public static Specification<Account> belongsToCustomer(UUID customerId) {
        return (root, query, cb) -> cb.equal(root.get("customer").get("id"), customerId);
    }
}
