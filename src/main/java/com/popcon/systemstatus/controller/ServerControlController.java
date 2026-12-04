package com.popcon.systemstatus.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.member.service.AdminActionException;
import com.popcon.systemstatus.dto.ManagedServers;
import com.popcon.systemstatus.service.ServerControlService;
import com.popcon.systemstatus.service.ServerControlService.Action;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Map;

/**
 * [A] 관리자: 서버 켜기·끄기·재시작·생성·삭제 (권한은 SecurityConfig의 /api/admin/**).
 * 세션의 권한은 로그인 시점 값이라, 바꾸는 요청은 서비스가 회원 ID로 DB의 관리자 권한을 다시 확인한다.
 */
@RestController
public class ServerControlController {
    private final ServerControlService service;

    public ServerControlController(ServerControlService service) {
        this.service = service;
    }

    @GetMapping("/api/admin/servers")
    public ManagedServers servers() {
        return service.list();
    }

    @PostMapping("/api/admin/servers/{id:[0-9a-f]{12,64}}/{action:start|stop|restart}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void act(@PathVariable String id, @PathVariable String action, @AuthenticationPrincipal LoginMember admin) {
        service.act(id, Action.valueOf(action.toUpperCase(Locale.ROOT)), adminId(admin));
    }

    /** 같은 서비스의 기존 서버를 본떠 한 대를 더 만들고 켠다 */
    @PostMapping("/api/admin/services/{name:spring|payment}/servers")
    @ResponseStatus(HttpStatus.CREATED)
    public ManagedServers.Server create(@PathVariable String name, @AuthenticationPrincipal LoginMember admin) {
        return service.create(name, adminId(admin));
    }

    /** 거부한 이유를 화면이 그대로 보여 줄 수 있게 message로 내보낸다 (기본 오류 응답에는 이유가 빠진다) */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> refused(ResponseStatusException e) {
        String reason = e.getReason() == null ? "요청을 처리하지 못했어요." : e.getReason();
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", reason));
    }

    @DeleteMapping("/api/admin/servers/{id:[0-9a-f]{12,64}}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void delete(@PathVariable String id, @AuthenticationPrincipal LoginMember admin) {
        service.delete(id, adminId(admin));
    }

    /** 관리자 권한이 없어졌거나 정지된 계정 (AdminGuard) */
    @ExceptionHandler(AdminActionException.class)
    public ResponseEntity<Map<String, String>> notAdmin(AdminActionException e) {
        return ResponseEntity.status(e.getStatus()).body(Map.of("message", e.getMessage()));
    }

    private static Long adminId(LoginMember admin) {
        if (admin == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return admin.getMemberId();
    }
}
