package com.qqbot.bot;

import com.qqbot.memory.GlobalDb;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 前端通过 X-Bot-Id 指定当前查看的机器人账号；
 * 缺省时仅当系统里只有一个账号才自动使用它；多账号必须显式传 X-Bot-Id。
 */
@Component
public class BotContextFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Bot-Id";

    private final GlobalDb globalDb;

    public BotContextFilter(GlobalDb globalDb) {
        this.globalDb = globalDb;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String raw = request.getHeader(HEADER);
        Long id = null;
        if (raw != null && !raw.isBlank()) {
            try {
                id = Long.parseLong(raw.trim());
            } catch (NumberFormatException ignored) {
                // 非法值按默认账号
            }
        }
        if (id == null || id <= 0 || !exists(id)) {
            id = firstAccountId();
        }
        // 接口数据一律不缓存，避免手机浏览器/运营商缓存旧数据
        response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0");
        response.setHeader("Pragma", "no-cache");
        response.setHeader("Expires", "0");
        try {
            if (id != null && id > 0) {
                BotContext.set(id);
            }
            chain.doFilter(request, response);
        } finally {
            BotContext.clear();
        }
    }

    /** 账号是否存在（防止手机上残留已删除账号的 id，读到空库） */
    private boolean exists(long id) {
        try (var c = globalDb.open();
             var ps = c.prepareStatement("SELECT 1 FROM bot_accounts WHERE id=?")) {
            ps.setLong(1, id);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private Long firstAccountId() {
        try (var c = globalDb.open();
             var ps = c.prepareStatement("SELECT id FROM bot_accounts ORDER BY id LIMIT 1");
             var rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : null;
        } catch (Exception e) {
            return 1L;
        }
    }
}
