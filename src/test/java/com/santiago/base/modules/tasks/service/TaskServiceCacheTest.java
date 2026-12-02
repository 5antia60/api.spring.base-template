package com.santiago.base.modules.tasks.service;

import com.santiago.base.core.config.CacheNames;
import com.santiago.base.modules.tasks.dto.CreateTaskDTO;
import com.santiago.base.modules.tasks.dto.ResponseTaskDTO;
import com.santiago.base.modules.tasks.entity.Task;
import com.santiago.base.modules.tasks.model.TaskStatus;
import com.santiago.base.modules.tasks.repository.TaskRepository;
import com.santiago.base.modules.users.entity.User;
import com.santiago.base.modules.users.model.UserRole;
import com.santiago.base.modules.users.repository.UserRepository;
import com.santiago.base.support.AbstractCacheIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.test.context.support.WithMockUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.NONE;

@SpringBootTest(webEnvironment = NONE)
@WithMockUser(roles = "ADMIN")
@DisplayName("TaskService — cache integration")
class TaskServiceCacheTest extends AbstractCacheIntegrationTest {

    @Autowired
    private TaskService taskService;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CacheManager cacheManager;

    private User savedUser;
    private Task savedTask;

    @BeforeEach
    void setUp() {
        cacheManager.getCacheNames().forEach(name -> {
            Cache cache = cacheManager.getCache(name);
            if (cache != null) cache.clear();
        });
        taskRepository.deleteAll();
        userRepository.deleteAll();

        savedUser = new User();
        savedUser.setName("Task Owner");
        savedUser.setEmail("owner@example.com");
        savedUser.setPassword("encoded-password");
        savedUser.setRole(UserRole.USER);
        savedUser.setIsActive(true);
        savedUser = userRepository.save(savedUser);

        Task task = new Task();
        task.setTitle("Cache Task");
        task.setDescription("Cache Description");
        task.setStatus(TaskStatus.PENDING);
        task.setUser(savedUser);
        task.setIsActive(true);
        savedTask = taskRepository.save(task);
    }

    @Nested
    @DisplayName("findById")
    class FindByIdCacheTests {

        @Test
        @DisplayName("should populate cache on first call (cache miss)")
        void shouldPopulateCacheOnFirstCall() {
            Cache tasksCache = cacheManager.getCache(CacheNames.TASKS);
            assertThat(tasksCache).isNotNull();
            assertThat(tasksCache.get(savedTask.getId())).isNull();

            taskService.findById(savedTask.getId());

            assertThat(tasksCache.get(savedTask.getId())).isNotNull();
        }

        @Test
        @DisplayName("should serve subsequent calls from cache (cache hit)")
        void shouldServeFromCacheOnSubsequentCalls() {
            taskService.findById(savedTask.getId());

            taskRepository.deleteAll();

            ResponseTaskDTO cached = taskService.findById(savedTask.getId());

            assertThat(cached).isNotNull();
            assertThat(cached.getId()).isEqualTo(savedTask.getId());
            assertThat(cached.getTitle()).isEqualTo("Cache Task");
        }
    }

    @Nested
    @DisplayName("update")
    class UpdateCacheTests {

        @Test
        @DisplayName("should update cache entry on update (write-through)")
        void shouldUpdateCacheEntryOnUpdate() {
            // Warm up individual cache
            taskService.findById(savedTask.getId());

            CreateTaskDTO dto = new CreateTaskDTO();
            dto.setTitle("Updated Task");
            dto.setDescription("Updated Description");
            dto.setStatus(TaskStatus.IN_PROGRESS);
            dto.setUserId(savedUser.getId());

            ResponseTaskDTO updated = taskService.update(savedTask.getId(), dto);

            Cache tasksCache = cacheManager.getCache(CacheNames.TASKS);
            assertThat(tasksCache).isNotNull();

            Cache.ValueWrapper cached = tasksCache.get(savedTask.getId());
            assertThat(cached).isNotNull();
            assertThat(((ResponseTaskDTO) cached.get()).getTitle()).isEqualTo("Updated Task");
            assertThat(updated.getTitle()).isEqualTo("Updated Task");
        }

        @Test
        @DisplayName("should evict tasks-list cache on update")
        void shouldEvictTasksListCacheOnUpdate() {
            Pageable pageable = PageRequest.of(0, 10);
            taskService.findAll(pageable);

            Cache listCache = cacheManager.getCache(CacheNames.TASKS_LIST);
            assertThat(listCache).isNotNull();
            String listKey = "0:10:UNSORTED";
            assertThat(listCache.get(listKey)).isNotNull();

            CreateTaskDTO dto = new CreateTaskDTO();
            dto.setTitle("Updated Task");
            dto.setDescription("Updated Description");
            dto.setStatus(TaskStatus.IN_PROGRESS);
            dto.setUserId(savedUser.getId());
            taskService.update(savedTask.getId(), dto);

            assertThat(listCache.get(listKey)).isNull();
        }
    }

    @Nested
    @DisplayName("create")
    class CreateCacheTests {

        @Test
        @DisplayName("should evict tasks-list cache on create")
        void shouldEvictTasksListCacheOnCreate() {
            Pageable pageable = PageRequest.of(0, 10);
            taskService.findAll(pageable);

            Cache listCache = cacheManager.getCache(CacheNames.TASKS_LIST);
            assertThat(listCache).isNotNull();
            String listKey = "0:10:UNSORTED";
            assertThat(listCache.get(listKey)).isNotNull();

            CreateTaskDTO dto = new CreateTaskDTO();
            dto.setTitle("New Task");
            dto.setDescription("New Description");
            dto.setStatus(TaskStatus.PENDING);
            dto.setUserId(savedUser.getId());
            taskService.create(dto);

            assertThat(listCache.get(listKey)).isNull();
        }
    }

    @Nested
    @DisplayName("delete")
    class DeleteCacheTests {

        @Test
        @DisplayName("should evict individual cache entry on delete")
        void shouldEvictIndividualCacheOnDelete() {
            taskService.findById(savedTask.getId());

            Cache tasksCache = cacheManager.getCache(CacheNames.TASKS);
            assertThat(tasksCache).isNotNull();
            assertThat(tasksCache.get(savedTask.getId())).isNotNull();

            taskService.delete(savedTask.getId());

            assertThat(tasksCache.get(savedTask.getId())).isNull();
        }

        @Test
        @DisplayName("should evict tasks-list cache on delete")
        void shouldEvictListCacheOnDelete() {
            Pageable pageable = PageRequest.of(0, 10);
            taskService.findAll(pageable);

            Cache listCache = cacheManager.getCache(CacheNames.TASKS_LIST);
            assertThat(listCache).isNotNull();
            String listKey = "0:10:UNSORTED";
            assertThat(listCache.get(listKey)).isNotNull();

            taskService.delete(savedTask.getId());

            assertThat(listCache.get(listKey)).isNull();
        }
    }
}
