package com.etranzact.etranzact.service;

public record ServiceContext(String userEmail) {

    public static ServiceContext of(String userEmail) {
        return new ServiceContext(userEmail);
    }
}
