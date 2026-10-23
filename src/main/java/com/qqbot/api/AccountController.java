package com.qqbot.api;

import com.qqbot.account.AccountService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 机器人账号：列表、新建实例、二维码、下线 */
@RestController
@RequestMapping("/api/account")
public class AccountController {

    private final AccountService account;

    public AccountController(AccountService account) {
        this.account = account;
    }

    @GetMapping("/list")
    public Map<String, Object> list() throws Exception {
        List<Map<String, Object>> items = account.list();
        return Map.of("items", items);
    }

    /** 新建一个独立 NapCat 实例（不碰现有账号） */
    @PostMapping("/create")
    public Map<String, Object> create(@RequestBody(required = false) Map<String, Object> body) throws Exception {
        String name = body == null ? null : String.valueOf(body.getOrDefault("name", ""));
        return account.create(name);
    }

    @GetMapping(value = "/{id}/qrcode", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> qrcode(@PathVariable long id) throws Exception {
        byte[] png = account.qrcode(id);
        if (png == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .header("Cache-Control", "no-store").body(png);
    }

    @PostMapping("/{id}/logout")
    public Map<String, Object> logout(@PathVariable long id) throws Exception {
        return account.logout(id);
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable long id) throws Exception {
        return account.get(id);
    }
}
