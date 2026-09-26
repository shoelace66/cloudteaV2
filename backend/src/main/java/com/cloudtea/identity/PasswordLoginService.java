package com.cloudtea.identity;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/** Password credentials never grant a role; every session separately rechecks membership/status. */
@Service
public class PasswordLoginService {
    private final JdbcClient jdbc;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    public PasswordLoginService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public String encode(String password) {
        // BCrypt consumes at most 72 bytes. Avoid ambiguous passwords after UTF-8 truncation.
        if (password == null || password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new ApiException(HttpStatus.BAD_REQUEST,"PASSWORD_POLICY","密码至少 12 个字符，UTF-8 长度不超过 72 字节");
        return encoder.encode(password);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public String authenticate(boolean admin, String username, String password) {
        if(password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
            throw new ApiException(HttpStatus.BAD_REQUEST,"PASSWORD_POLICY","密码 UTF-8 长度不超过 72 字节");
        String table = admin ? "admin_account" : "merchant_credential";
        String idColumn = admin ? "id" : "user_id";
        var rows = jdbc.sql("SELECT " + idColumn + "::text actor_id,password_hash,(locked_until>now()) locked" +
                        (admin ? ",status" : "") + " FROM " + table + " WHERE username=:name FOR UPDATE")
                .param("name",username).query().listOfRows();
        Map<String,Object> row = rows.isEmpty() ? Map.of() : rows.getFirst();
        boolean valid = encoder.matches(password, row.isEmpty() ? dummyHash : row.get("password_hash").toString());
        if (Boolean.TRUE.equals(row.get("locked")))
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"LOGIN_LOCKED","登录尝试过多，请 15 分钟后重试");
        if (!valid || row.isEmpty() || (admin && !"ACTIVE".equals(row.get("status")))) {
            if (!row.isEmpty()) jdbc.sql("UPDATE " + table + " SET failed_attempts=failed_attempts+1," +
                            "locked_until=CASE WHEN failed_attempts+1>=5 THEN now()+interval '15 minutes' ELSE locked_until END WHERE username=:name")
                    .param("name",username).update();
            throw new ApiException(HttpStatus.UNAUTHORIZED,"LOGIN_INVALID","账号或密码错误，或账号不可用");
        }
        jdbc.sql("UPDATE " + table + " SET failed_attempts=0,locked_until=NULL WHERE username=:name").param("name",username).update();
        return row.get("actor_id").toString();
    }
}
