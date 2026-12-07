package com.app.my_project.controller;

import com.app.my_project.entity.AdminEntity;
import com.app.my_project.service.StaffService;
import com.app.my_project.service.StaffService.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class StaffControllerTest {

    @Test
    @DisplayName("ผลของ StaffService → HTTP status")
    void respondMapsOutcomes() {
        AdminEntity a = new AdminEntity();
        a.setEmail("x@empbakery.com");
        assertThat(StaffController.respond(StaffService.Result.ok(a), "ok").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(StaffController.respond(StaffService.Result.of(Outcome.FORBIDDEN), "ok").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(StaffController.respond(StaffService.Result.of(Outcome.OWNER_UNIQUE), "ok").getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(StaffController.respond(StaffService.Result.of(Outcome.OWNER_PROTECTED), "ok").getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(StaffController.respond(StaffService.Result.invalid("x"), "ok").getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(StaffController.respond(StaffService.Result.of(Outcome.NOT_FOUND), "ok").getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }
}
