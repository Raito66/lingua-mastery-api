package com.linguamastery.api.security;

import lombok.Getter;
import org.springframework.security.core.userdetails.User;

import java.util.Collections;

/** 除了帳號密碼，還帶著用來判斷 token 是否已失效的 loginStamp */
@Getter
public class LoginUser extends User {

    private final String loginStamp;

    public LoginUser(com.linguamastery.api.model.User user) {
        super(user.getEmail(), user.getPassword(), Collections.emptyList());
        this.loginStamp = user.getLoginStamp();
    }
}
