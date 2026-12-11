package dev.enzo.giacpe.alert.infrastructure.web;

import dev.enzo.giacpe.alert.application.ListActiveAttention;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
class ActiveAttentionController {

    private final ListActiveAttention attention;

    ActiveAttentionController(ListActiveAttention attention) {
        this.attention = attention;
    }

    @GetMapping("/api/dashboard/active-attention")
    ResponseEntity<List<ActiveAttentionResponse>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attention.list().stream().map(ActiveAttentionResponse::from).toList());
    }
}
