package dev.aiboard.project;

import dev.aiboard.event.BoardEvent;
import dev.aiboard.event.BoardEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
public class ProjectMetadataService {

    private final ProjectRepository projects;
    private final BoardEventPublisher events;

    public ProjectMetadataService(ProjectRepository projects, BoardEventPublisher events) {
        this.projects = projects;
        this.events = events;
    }

    @Transactional
    public Outcome update(Long id, String expectedName, String expectedDescription, String name, String description) {
        String trimmedName = ProjectService.validateName(name);
        Project project = projects.findByIdForUpdate(id).orElse(null);
        if (project == null) return Outcome.MISSING;
        if (!"ACTIVE".equals(project.getStatus())) return Outcome.ARCHIVED;
        if (!Objects.equals(expectedName, project.getName())
                || !Objects.equals(expectedDescription, project.getDescription())) {
            return Outcome.CONFLICT;
        }
        if (Objects.equals(trimmedName, project.getName()) && Objects.equals(description, project.getDescription())) {
            return Outcome.SAVED;
        }
        String normalized = Project.normalizeName(trimmedName);
        if (!normalized.equals(project.getNormalizedName()) && projects.findByNormalizedName(normalized).isPresent()) {
            return Outcome.DUPLICATE_NAME;
        }
        project.updateMetadata(trimmedName, description);
        projects.saveAndFlush(project);
        events.publish(BoardEvent.projectUpdated(id));
        return Outcome.SAVED;
    }

    public enum Outcome { SAVED, MISSING, ARCHIVED, CONFLICT, DUPLICATE_NAME }
}
