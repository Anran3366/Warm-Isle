package com.qqbot.api;

import com.qqbot.account.AccountService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 机器人账号：状态、扫码登录、下线 */
@RestController
@RequestMapping("/api/account")
public class AccountController {

    private final AccountService account;

    public AccountController(AccountService account) {
        this.account = account;
    }

    @GetMapping
    public Map<String, Object> status() {
        return account.status();
    }

    /** 添加/重新登录：重启 NapCat，前端轮询二维码 */
    @PostMapping("/login")
    public Map<String, Object> login() {
        return account.startLogin();
    }

    @GetMapping(value = "/qrcode", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> qrcode() throws Exception {
        byte[] png = account.qrcode();
        if (png == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .header("Cache-Control", "no-store")
                .body(png);
    }

    @PostMapping("/logout")
    public Map<String, Object> logout() {
        return account.logout();
    }
}
