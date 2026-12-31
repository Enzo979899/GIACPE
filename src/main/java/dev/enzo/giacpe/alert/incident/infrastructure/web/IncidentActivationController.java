package dev.enzo.giacpe.alert.incident.infrastructure.web;

import dev.enzo.giacpe.alert.incident.activation.application.IncidentActivationService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/incidents")
public class IncidentActivationController {

    private final IncidentActivationService activation;

    public IncidentActivationController(IncidentActivationService activation) {
        this.activation = activation;
    }

    @PostMapping("/{id}/activation")
    public IncidentResponse activate(@PathVariable UUID id) {
        return IncidentResponse.from(activation.activate(id));
    }
}
