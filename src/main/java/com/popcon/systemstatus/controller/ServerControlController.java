package com.popcon.systemstatus.controller;

import com.popcon.systemstatus.dto.ManagedServers;
import com.popcon.systemstatus.service.ServerControlService;
import com.popcon.systemstatus.service.ServerControlService.Action;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.Locale;
import java.util.Map;

/** [A] 관리자: 서버 켜기·끄기·재시작·생성·삭제 (권한은 SecurityConfig의 /api/admin/**) */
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
    public void act(@PathVariable String id, @PathVariable String action, Principal principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        service.act(id, Action.valueOf(action.toUpperCase(Locale.ROOT)), principal.getName());
    }

    /** 같은 서비스의 기존 서버를 본떠 한 대를 더 만들고 켠다 */
    @PostMapping("/api/admin/services/{name:spring|payment}/servers")
    @ResponseStatus(HttpStatus.CREATED)
    public ManagedServers.Server create(@PathVariable String name, Principal principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return service.create(name, principal.getName());
    }

    /** 거부한 이유를 화면이 그대로 보여 줄 수 있게 message로 내보낸다 (기본 오류 응답에는 이유가 빠진다) */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> refused(ResponseStatusException e) {
        String reason = e.getReason() == null ? "요청을 처리하지 못했어요." : e.getReason();
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", reason));
    }

    @DeleteMapping("/api/admin/servers/{id:[0-9a-f]{12,64}}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void delete(@PathVariable String id, Principal principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        service.delete(id, principal.getName());
    }
}
