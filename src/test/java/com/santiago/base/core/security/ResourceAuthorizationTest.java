package com.santiago.base.core.security;

import com.santiago.base.core.config.CacheNames;
import com.santiago.base.core.exceptions.GlobalExceptionHandler;
import com.santiago.base.core.i18n.MessageResolverService;
import com.santiago.base.core.pagination.service.PaginationService;
import com.santiago.base.modules.tasks.controller.TaskController;
import com.santiago.base.modules.tasks.repository.TaskRepository;
import com.santiago.base.modules.tasks.service.TaskService;
import com.santiago.base.modules.users.controller.UserController;
import com.santiago.base.modules.users.model.UserRole;
import com.santiago.base.modules.users.repository.UserRepository;
import com.santiago.base.modules.users.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Optional;

import static com.santiago.base.support.TestFixtures.session;
import static com.santiago.base.support.TestFixtures.task;
import static com.santiago.base.support.TestFixtures.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {TaskController.class, UserController.class})
@Import({SecurityConfig.class, SecurityErrorHandler.class, GlobalExceptionHandler.class,
        MessageResolverService.class, TaskService.class, UserService.class, PaginationService.class,
        ResourceAuthorizationTest.CacheConfiguration.class})
class ResourceAuthorizationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private CacheManager cacheManager;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserDetailsService userDetailsService;

    @MockitoBean(name = "taskRepository")
    private TaskRepository taskRepository;

    @MockitoBean
    private UserRepository userRepository;

    @BeforeEach
    void clearCaches() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    @Test
    void onlyOwnerAndAdminCanReadCachedUser() throws Exception {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L, UserRole.USER)));

        mvc.perform(get("/api/users/1").with(asUser(1L, UserRole.USER))).andExpect(status().isOk());
        assertThat(cacheManager.getCache(CacheNames.USERS).get(1L)).isNotNull();
        mvc.perform(get("/api/users/1").with(asUser(2L, UserRole.USER))).andExpect(status().isForbidden());
        mvc.perform(get("/api/users/1").with(asUser(2L, UserRole.ADMIN))).andExpect(status().isOk());
    }

    @Test
    void onlyAdminCanListUsers() throws Exception {
        when(userRepository.findAll(any(Pageable.class))).thenReturn(Page.empty());

        mvc.perform(get("/api/users").with(asUser(2L, UserRole.ADMIN))).andExpect(status().isOk());
        mvc.perform(get("/api/users").with(asUser(2L, UserRole.USER))).andExpect(status().isForbidden());
    }

    @Test
    void onlyAdminCanListAnotherUsersTasks() throws Exception {
        when(taskRepository.findByUserId(any(), any())).thenReturn(Page.empty());

        mvc.perform(get("/api/tasks").param("userId", "1").with(asUser(2L, UserRole.ADMIN)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/tasks").param("userId", "1").with(asUser(2L, UserRole.USER)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/tasks").param("userId", "1").with(asUser(1L, UserRole.USER)))
                .andExpect(status().isOk());
    }

    @Test
    void anotherUserCannotReadCachedTask() throws Exception {
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task(10L, user(1L, UserRole.USER))));
        when(taskRepository.existsByIdAndUserId(10L, 1L)).thenReturn(true);

        mvc.perform(get("/api/tasks/10").with(asUser(1L, UserRole.USER))).andExpect(status().isOk());
        assertThat(cacheManager.getCache(CacheNames.TASKS).get(10L)).isNotNull();
        mvc.perform(get("/api/tasks/10").with(asUser(2L, UserRole.USER))).andExpect(status().isForbidden());
        mvc.perform(get("/api/tasks/10").with(asUser(2L, UserRole.ADMIN))).andExpect(status().isOk());
    }

    @Test
    void userCannotCreateOrEditAnotherUsersTask() throws Exception {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L, UserRole.USER)));
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task(10L, user(1L, UserRole.USER))));
        when(taskRepository.existsByIdAndUserId(10L, 1L)).thenReturn(true);
        when(taskRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        String taskBody = """
                {"title":"Updated task","description":"Updated description","status":"PENDING","userId":1}
                """;

        mvc.perform(post("/api/tasks").with(asUser(2L, UserRole.USER))
                        .contentType(MediaType.APPLICATION_JSON).content(taskBody))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/tasks/10").with(asUser(2L, UserRole.USER))
                        .contentType(MediaType.APPLICATION_JSON).content(taskBody))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/tasks/10").with(asUser(2L, UserRole.USER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Updated task\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/tasks").with(asUser(1L, UserRole.USER))
                        .contentType(MediaType.APPLICATION_JSON).content(taskBody))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/tasks/10").with(asUser(1L, UserRole.USER))
                        .contentType(MediaType.APPLICATION_JSON).content(taskBody))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/tasks/10").with(asUser(2L, UserRole.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Updated task\"}"))
                .andExpect(status().isOk());
    }

    private RequestPostProcessor asUser(Long id, UserRole role) {
        UserSessionModel principal = session(id, role);
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()));
    }

    @TestConfiguration
    @EnableCaching
    static class CacheConfiguration {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(CacheNames.USERS, CacheNames.USERS_LIST,
                    CacheNames.TASKS, CacheNames.TASKS_LIST);
        }
    }
}
