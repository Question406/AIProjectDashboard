package dev.aiboard.web;

import dev.aiboard.common.BoardException;
import dev.aiboard.project.ProjectMetadataService;
import dev.aiboard.project.ProjectService;
import dev.aiboard.task.TaskDetailService;
import dev.aiboard.task.TaskEditService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.util.Objects;
import java.util.Set;

@RestController
public class MetadataEditingController {

    private final MetadataEditingAccess access;
    private final ProjectMetadataService metadata;
    private final ProjectService projects;
    private final TaskEditService taskEdits;
    private final TaskDetailService taskDetails;

    public MetadataEditingController(MetadataEditingAccess access, ProjectMetadataService metadata,
                                     ProjectService projects, TaskEditService taskEdits, TaskDetailService taskDetails) {
        this.access = access;
        this.metadata = metadata;
        this.projects = projects;
        this.taskEdits = taskEdits;
        this.taskDetails = taskDetails;
    }

    @PatchMapping(path = "/api/projects/{id}/metadata", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<EditResponse> updateProject(@PathVariable Long id, @RequestBody JsonNode request,
                                                      HttpServletRequest http) {
        access.requireSameOrigin(http);
        requireFields(request, Set.of("name", "description", "expected"));
        var expected = request.get("expected");
        requireFields(expected, Set.of("name", "description"));
        String name = readName(request, 200);
        String description = readDescription(request);
        try {
            return switch (metadata.update(id, readName(expected, 200), readDescription(expected), name, description)) {
                case SAVED -> saved(projectMetadata(id));
                case ARCHIVED, CONFLICT -> conflict(projectMetadata(id));
                case MISSING -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                case DUPLICATE_NAME -> duplicateName();
            };
        } catch (DataIntegrityViolationException e) {
            // The unique indexes also cover concurrent edits of two different projects.
            if (projects.findByNameIgnoreCase(name).filter(project -> !project.id().equals(id)).isPresent()) {
                return duplicateName();
            }
            throw e;
        }
    }

    @PatchMapping(path = "/api/projects/{id}/tasks/{taskId}/metadata", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<EditResponse> updateTask(@PathVariable Long id, @PathVariable Long taskId,
                                                   @RequestBody JsonNode request, HttpServletRequest http) {
        access.requireSameOrigin(http);
        requireFields(request, Set.of("name", "description", "version"));
        String title = readName(request, 300);
        String description = readDescription(request);
        JsonNode version = request.get("version");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        long expectedVersion = version.longValue();
        Metadata latest = taskMetadata(id, taskId);
        if (!latest.editable() || latest.version() != expectedVersion) return conflict(latest);
        try {
            // A null description on this API clears it. The task service uses null to mean "leave as is".
            taskEdits.updateTaskDetails(taskId, title,
                    Objects.equals(description, latest.description()) ? null : Objects.toString(description, ""),
                    null, expectedVersion);
        } catch (OptimisticLockingFailureException e) {
            return conflict(taskMetadata(id, taskId));
        } catch (BoardException e) {
            latest = taskMetadata(id, taskId);
            if (!latest.editable() || latest.version() != expectedVersion) return conflict(latest);
            throw e;
        }
        return saved(taskMetadata(id, taskId));
    }

    private Metadata projectMetadata(Long id) {
        var project = projects.getById(id);
        return new Metadata(project.name(), project.description(), null, "ACTIVE".equals(project.status()));
    }

    private Metadata taskMetadata(Long id, Long taskId) {
        try {
            var task = taskDetails.getTaskDetail(id, taskId);
            boolean editable = "ACTIVE".equals(projects.getById(id).status())
                    && ("TODO".equals(task.status()) || "BLOCKED".equals(task.status()));
            return new Metadata(task.title(), task.description(), task.version(), editable);
        } catch (BoardException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private static void requireFields(JsonNode node, Set<String> fields) {
        if (node == null || !node.isObject() || node.size() != fields.size()
                || !node.propertyNames().containsAll(fields)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private static String readName(JsonNode node, int limit) {
        JsonNode value = node.get("name");
        if (value.isTextual()) {
            String name = value.stringValue().trim();
            if (!name.isBlank() && name.length() <= limit) return name;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private static String readDescription(JsonNode node) {
        JsonNode value = node.get("description");
        if (value.isNull()) return null;
        if (value.isTextual()) return value.stringValue();
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private static ResponseEntity<EditResponse> saved(Metadata latest) {
        return ResponseEntity.ok(new EditResponse(null, latest));
    }

    private static ResponseEntity<EditResponse> conflict(Metadata latest) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new EditResponse("conflict", latest));
    }

    private static ResponseEntity<EditResponse> duplicateName() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new EditResponse("duplicate_name", null));
    }

    record Metadata(String name, String description, Long version, boolean editable) {}
    record EditResponse(String error, Metadata latest) {}
}
