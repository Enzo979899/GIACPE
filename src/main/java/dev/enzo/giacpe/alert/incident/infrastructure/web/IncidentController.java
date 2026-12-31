package dev.enzo.giacpe.alert.incident.infrastructure.web;

import dev.enzo.giacpe.alert.incident.assignment.application.IncidentAssignmentService;
import dev.enzo.giacpe.alert.incident.application.IncidentQueryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    private final IncidentAssignmentService assignments;
    private final IncidentQueryService incidents;

    public IncidentController(IncidentAssignmentService assignments, IncidentQueryService incidents) {
        this.assignments = assignments;
        this.incidents = incidents;
    }

    @GetMapping
    public List<IncidentResponse> list(@RequestParam(defaultValue = "false") boolean archived) {
        return incidents.list(archived).stream().map(IncidentResponse::from).toList();
    }

    @GetMapping("/{id}")
    public IncidentResponse detail(@PathVariable UUID id) {
        return IncidentResponse.from(incidents.detail(id));
    }

    @PostMapping("/{id}/assignment")
    public IncidentResponse assign(@PathVariable UUID id, @Valid @RequestBody AssignmentRequest request) {
        return IncidentResponse.from(assignments.assign(id, request.officerId()));
    }

    public record AssignmentRequest(@NotNull UUID officerId) {}

    @PutMapping("/{id}/assignment")
    public IncidentResponse reassign(@PathVariable UUID id, @Valid @RequestBody AssignmentRequest request) {
        return IncidentResponse.from(assignments.reassign(id, request.officerId()));
    }

    @DeleteMapping("/{id}/assignment")
    public IncidentResponse remove(@PathVariable UUID id) {
        return IncidentResponse.from(assignments.remove(id));
    }
}
