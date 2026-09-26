package com.cloudtea.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Opt-in first-account provisioning. No default login or password is shipped. */
@Component
public class AdminBootstrap implements ApplicationRunner {
    private final JdbcClient jdbc;
    private final String username;
    private final String passwordHash;

    public AdminBootstrap(JdbcClient jdbc,
                          @Value("${cloudtea.admin.bootstrap-username:}") String username,
                          @Value("${cloudtea.admin.bootstrap-password-hash:}") String passwordHash) {
        this.jdbc=jdbc; this.username=username; this.passwordHash=passwordHash;
    }

    @Override public void run(ApplicationArguments args) {
        if (username.isBlank() && passwordHash.isBlank()) return;
        if (!username.matches("[a-zA-Z0-9_.-]{3,64}") || !passwordHash.matches("\\$2[aby]\\$(1[0-6])\\$[./A-Za-z0-9]{53}"))
            throw new IllegalStateException("Admin bootstrap requires username and a BCrypt hash (cost 10–16); never configure a plaintext password");
        jdbc.sql("INSERT INTO admin_account(username,password_hash,display_name) VALUES (:name,:hash,'平台管理员') ON CONFLICT(username) DO NOTHING")
                .param("name",username).param("hash",passwordHash).update();
    }
}
