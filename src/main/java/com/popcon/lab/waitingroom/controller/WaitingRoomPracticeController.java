package com.popcon.lab.waitingroom.controller;

import java.security.Principal;
import com.popcon.lab.waitingroom.service.WaitingRoomLessonService;
import com.popcon.lab.waitingroom.dto.WaitingStatus;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.server.ResponseStatusException;


@RestController
@Profile("waiting-room-practice")
public class WaitingRoomPracticeController {

    private final WaitingRoomLessonService service;

    public WaitingRoomPracticeController(WaitingRoomLessonService service) {
        this.service = service;
    }

    @GetMapping({"/study/waiting-room/{roomId}/status", "/study/waiting-room/{roomId}/members/{memberId}"})
    public ResponseEntity<WaitingStatus> status(
            @PathVariable("roomId") long roomId,
            @PathVariable(value = "memberId", required = false) String memberId,
            Principal principal,
            CsrfToken csrfToken
    ) {
        String signedInMember = principal.getName();
        if (memberId != null && !signedInMember.equals(memberId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Waiting-Member", signedInMember)
                .header("X-CSRF-Header", csrfToken.getHeaderName())
                .header("X-CSRF-Token", csrfToken.getToken())
                .body(service.getPeopleAhead(signedInMember, roomId));
    }

   @PostMapping("/study/waiting-room/{roomId}/join")
    public void join(
            @PathVariable("roomId") long roomId,
            Principal principal
    ) {
        service.join(principal.getName(), roomId);
    }
    
    @PostMapping("/study/watiting-room/{roomid}/make")
    public String postMethodName(@RequestBody String entity) {
        //TODO: process POST request
        
        return entity;
    }
    

}
