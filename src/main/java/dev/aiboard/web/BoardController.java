package dev.aiboard.web;

import dev.aiboard.task.DependencyGraphService;
import dev.aiboard.task.TaskService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class BoardController {

    private final BoardQuery boardQuery;
    private final TaskService taskService;
    private final DependencyGraphService dependencyGraphService;
    private final MetadataEditingAccess metadataEditing;

    public BoardController(BoardQuery boardQuery, TaskService taskService,
                           DependencyGraphService dependencyGraphService, MetadataEditingAccess metadataEditing) {
        this.boardQuery = boardQuery;
        this.taskService = taskService;
        this.dependencyGraphService = dependencyGraphService;
        this.metadataEditing = metadataEditing;
    }

    @GetMapping("/api/projects/{id}/board")
    public BoardQuery.BoardView getBoard(@PathVariable("id") Long id, HttpServletRequest request) {
        return boardQuery.getBoard(id, metadataEditing.available(request));
    }

    @GetMapping("/api/projects/{id}/tasks/{taskId}/history")
    public List<TaskService.TaskLogDto> getTaskHistory(@PathVariable("id") Long id,
                                                          @PathVariable("taskId") Long taskId) {
        return taskService.getHistory(id, taskId);
    }

    @GetMapping("/api/projects/{id}/dependencies")
    public DependencyGraphService.DependencyGraph getDependencies(@PathVariable("id") Long id) {
        return dependencyGraphService.getDependencyGraph(id);
    }
}
