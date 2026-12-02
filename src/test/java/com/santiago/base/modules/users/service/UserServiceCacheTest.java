package com.santiago.base.modules.users.service;

import com.santiago.base.core.config.CacheNames;
import com.santiago.base.modules.users.dto.ResponseUserDTO;
import com.santiago.base.modules.users.dto.UserDTO;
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

import static com.santiago.base.support.TestFixtures.session;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.NONE;

@SpringBootTest(webEnvironment = NONE)
@WithMockUser(roles = "ADMIN")
@DisplayName("UserService — cache integration")
class UserServiceCacheTest extends AbstractCacheIntegrationTest {

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CacheManager cacheManager;

    private User savedUser;

    @BeforeEach
    void setUp() {
        cacheManager.getCacheNames().forEach(name -> {
            Cache cache = cacheManager.getCache(name);
            if (cache != null) cache.clear();
        });
        userRepository.deleteAll();

        User user = new User();
        user.setName("Cache User");
        user.setEmail("cache@example.com");
        user.setPassword("encoded-password");
        user.setRole(UserRole.USER);
        user.setIsActive(true);
        savedUser = userRepository.save(user);
    }

    @Nested
    @DisplayName("findById")
    class FindByIdCacheTests {

        @Test
        @DisplayName("should populate cache on first call (cache miss)")
        void shouldPopulateCacheOnFirstCall() {
            Cache usersCache = cacheManager.getCache(CacheNames.USERS);
            assertThat(usersCache).isNotNull();
            assertThat(usersCache.get(savedUser.getId())).isNull();

            userService.findById(savedUser.getId(), session(savedUser.getId(), UserRole.USER));

            assertThat(usersCache.get(savedUser.getId())).isNotNull();
        }

        @Test
        @DisplayName("should serve subsequent calls from cache (cache hit)")
        void shouldServeFromCacheOnSubsequentCalls() {
            userService.findById(savedUser.getId(), session(savedUser.getId(), UserRole.USER));

            userRepository.deleteAll();

            ResponseUserDTO cached = userService.findById(savedUser.getId(), session(savedUser.getId(), UserRole.USER));

            assertThat(cached).isNotNull();
            assertThat(cached.getId()).isEqualTo(savedUser.getId());
            assertThat(cached.getEmail()).isEqualTo("cache@example.com");
        }
    }

    @Nested
    @DisplayName("update")
    class UpdateCacheTests {

        @Test
        @DisplayName("should update cache entry on update (write-through)")
        void shouldUpdateCacheEntryOnUpdate() {
            userService.findById(savedUser.getId(), session(savedUser.getId(), UserRole.USER));

            UserDTO dto = new UserDTO("Updated Name", "updated@example.com");
            ResponseUserDTO updated = userService.update(savedUser.getId(), dto, session(savedUser.getId(), UserRole.USER));

            Cache usersCache = cacheManager.getCache(CacheNames.USERS);
            assertThat(usersCache).isNotNull();

            Cache.ValueWrapper cached = usersCache.get(savedUser.getId());
            assertThat(cached).isNotNull();
            assertThat(((ResponseUserDTO) cached.get()).getName()).isEqualTo("Updated Name");
            assertThat(updated.getName()).isEqualTo("Updated Name");
        }

        @Test
        @DisplayName("should evict users-list cache on update")
        void shouldEvictUsersListCacheOnUpdate() {
            Pageable pageable = PageRequest.of(0, 10);
            userService.findAll(pageable);

            Cache listCache = cacheManager.getCache(CacheNames.USERS_LIST);
            assertThat(listCache).isNotNull();
            String listKey = "0:10:UNSORTED";
            assertThat(listCache.get(listKey)).isNotNull();

            UserDTO dto = new UserDTO("Updated Name", "updated@example.com");
            userService.update(savedUser.getId(), dto, session(savedUser.getId(), UserRole.USER));

            assertThat(listCache.get(listKey)).isNull();
        }
    }

    @Nested
    @DisplayName("delete")
    class DeleteCacheTests {

        @Test
        @DisplayName("should evict individual cache entry on delete")
        void shouldEvictIndividualCacheOnDelete() {
            userService.findById(savedUser.getId(), session(savedUser.getId(), UserRole.USER));

            Cache usersCache = cacheManager.getCache(CacheNames.USERS);
            assertThat(usersCache).isNotNull();
            assertThat(usersCache.get(savedUser.getId())).isNotNull();

            userService.delete(savedUser.getId());

            assertThat(usersCache.get(savedUser.getId())).isNull();
        }

        @Test
        @DisplayName("should evict users-list cache on delete")
        void shouldEvictListCacheOnDelete() {
            Pageable pageable = PageRequest.of(0, 10);
            userService.findAll(pageable);

            Cache listCache = cacheManager.getCache(CacheNames.USERS_LIST);
            assertThat(listCache).isNotNull();
            String listKey = "0:10:UNSORTED";
            assertThat(listCache.get(listKey)).isNotNull();

            userService.delete(savedUser.getId());

            assertThat(listCache.get(listKey)).isNull();
        }
    }
}
