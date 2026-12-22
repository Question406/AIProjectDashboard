package dev.aiboard.web;

import dev.aiboard.project.ProjectService;
import dev.aiboard.task.TaskDetailService;
import dev.aiboard.task.TaskEditService;
import dev.aiboard.task.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "board.web.metadata-editing=true",
        "spring.datasource.url=jdbc:h2:mem:metadata-editing;DB_CLOSE_DELAY=-1",
        "board.backup.schedule.enabled=false"
})
@AutoConfigureMockMvc
class MetadataEditingIntegrationTest {

    private static final String ORIGIN = "http://localhost";

    @Autowired private MockMvc mvc;
    @Autowired private ProjectService projects;
    @Autowired private TaskService tasks;
    @Autowired private TaskDetailService details;
    @Autowired private TaskEditService edits;
    @Autowired private ObjectMapper json;

    @Test
    void projectEditKeepsItsIdentityAndReportsNameAndContentConflicts() throws Exception {
        long id = projects.createProject("Original project", "Original description").project().id();
        projects.createProject("Existing name", null);
        String path = "/api/projects/" + id + "/metadata";
        var baseline = Map.of("name", "Original project", "description", "Original description");

        mvc.perform(get("/api/projects/{id}/board", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.metadataEditing").value(true));
        mvc.perform(patch(path).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", " existing NAME ", "description", "New description", "expected", baseline))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("duplicate_name"));
        var edit = Map.of("name", "Renamed project", "description", "New description", "expected", baseline);
        mvc.perform(patch(path).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(edit)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.latest.description").value("New description"));
        assertThat(projects.findByNameIgnoreCase("RENAMED PROJECT")).get()
                .extracting(ProjectService.ProjectDto::id).isEqualTo(id);
        assertThat(projects.findByNameIgnoreCase("Original project")).isEmpty();
        mvc.perform(patch(path).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(edit)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.latest.name").value("Renamed project"));
    }

    @Test
    void taskEditReusesItsVersionChecksAndLeavesDependencyAndStatusIntact() throws Exception {
        long project = projects.createProject("Tasks project", "").project().id();
        var created = tasks.createTasks(project, List.of(
                new TaskService.TaskInput("Prerequisite", "", "OTHER"),
                new TaskService.TaskInput("First title", "Initial notes", "DOC", List.of(1), List.of())));
        long target = created.get(1).id();
        var before = details.getTaskDetail(project, target);
        edits.updateTaskDetails(target, "Changed by MCP", null, null, before.version());
        String path = "/api/projects/" + project + "/tasks/" + target + "/metadata";

        mvc.perform(patch(path).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(taskEdit(before.version())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.latest.name").value("Changed by MCP"));
        long currentVersion = details.getTaskDetail(project, target).version();
        mvc.perform(patch(path).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(taskEdit(currentVersion)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.latest.name").value("New task title"));

        var after = details.getTaskDetail(project, target);
        assertThat(after.description()).isEmpty();
        assertThat(after.status()).isEqualTo("TODO");
        assertThat(after.category()).isEqualTo(before.category());
        assertThat(after.prerequisites()).isEqualTo(before.prerequisites());
        assertThat(after.history().getLast().note()).contains("update_task_details");
        long otherProject = projects.createProject("Other tasks project", "").project().id();
        mvc.perform(patch("/api/projects/{id}/tasks/{taskId}/metadata", otherProject, target)
                        .header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(taskEdit(after.version())))
                .andExpect(status().isNotFound());
    }

    @Test
    void writeRequiresSameOriginAndOnlyAcceptsMetadataFields() throws Exception {
        long id = projects.createProject("Origin checks", null).project().id();
        String path = "/api/projects/" + id + "/metadata";
        String body = """
                {"name":"Renamed","description":null,"expected":{"name":"Origin checks","description":null}}
                """;
        mvc.perform(patch(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(patch(path).header("Origin", "http://localhost:9999")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(patch(path).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"Renamed\"", "\"Renamed\",\"status\":\"ARCHIVED\"")))
                .andExpect(status().isBadRequest());
        assertThat(projects.getById(id).name()).isEqualTo("Origin checks");
        assertThat(projects.getById(id).status()).isEqualTo("ACTIVE");
    }

    @Test
    void claimedTaskCannotBeEditedInTheBrowser() throws Exception {
        var project = projects.createProject("Claimed task project", null).project();
        var task = tasks.createTasks(project.id(), List.of(new TaskService.TaskInput("Claimed", null, "OTHER"))).getFirst();
        tasks.claimNextTask(project.name(), "OTHER", "test-worker");
        var claimed = details.getTaskDetail(project.id(), task.id());
        assertThat(claimed.status()).isEqualTo("IN_PROGRESS");
        mvc.perform(patch("/api/projects/{id}/tasks/{taskId}/metadata", project.id(), task.id())
                        .header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(taskEdit(claimed.version())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.latest.editable").value(false));
        assertThat(details.getTaskDetail(project.id(), task.id()).title()).isEqualTo("Claimed");
    }

    private String taskEdit(long version) {
        return """
                {"name":"New task title","description":null,"version":%d}
                """.formatted(version);
    }
}
