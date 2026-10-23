package com.qqbot.bot;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 前端通过 X-Bot-Id 指定当前查看的机器人账号；
 * 缺省时用默认账号（id=1），保持旧客户端可用。
 */
@Component
public class BotContextFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Bot-Id";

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
        try {
            if (id != null && id > 0) {
                BotContext.set(id);
            }
            chain.doFilter(request, response);
        } finally {
            BotContext.clear();
        }
    }
}
