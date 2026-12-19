package com.narvalo.photoservice.exception;

import com.narvalo.photoservice.controller.AdminGroupController;
import com.narvalo.photoservice.service.GroupService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies that {@link GlobalExceptionHandler} produces the standard error format for each failure category.
 */
@ExtendWith(MockitoExtension.class)
class GlobalExceptionHandlerTest {

    @Mock
    private GroupService groupService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AdminGroupController(groupService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void notFound_returns404WithStandardBody() throws Exception {
        when(groupService.getGroup(7L)).thenThrow(new ResourceNotFoundException("Group not found with ID: 7"));

        mockMvc.perform(get("/api/v1/admin/groups/7"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Group not found with ID: 7"))
                .andExpect(jsonPath("$.path").value("/api/v1/admin/groups/7"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.fields").doesNotExist());
    }

    @Test
    void validationFailure_returns400WithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/v1/admin/groups")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fields[0].field").value("name"))
                .andExpect(jsonPath("$.fields[0].message").value("Name is required"));
    }

    @Test
    void malformedBody_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/admin/groups")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed request body"));
    }

    @Test
    void illegalArgument_returns400WithMessage() throws Exception {
        when(groupService.getAllGroups()).thenThrow(new IllegalArgumentException("Bad filter"));

        mockMvc.perform(get("/api/v1/admin/groups"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Bad filter"));
    }

    @Test
    void dataIntegrityViolation_returns409WithoutLeakingSql() throws Exception {
        doThrow(new DataIntegrityViolationException("FK_GROUP violation: insert into ..."))
                .when(groupService).deleteGroup(3L);

        mockMvc.perform(delete("/api/v1/admin/groups/3"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("The request conflicts with existing data (e.g. the resource is still in use)"));
    }

    @Test
    void duplicateResource_returns409WithSpecificMessage() throws Exception {
        when(groupService.getAllGroups())
                .thenThrow(new DuplicateResourceException("A group named 'Family' already exists"));

        mockMvc.perform(get("/api/v1/admin/groups"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("A group named 'Family' already exists"));
    }

    @Test
    void unexpectedError_returns500WithGenericMessage() throws Exception {
        when(groupService.getAllGroups()).thenThrow(new NullPointerException("internal detail"));

        mockMvc.perform(get("/api/v1/admin/groups"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }
}
