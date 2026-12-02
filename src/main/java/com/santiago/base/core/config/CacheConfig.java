package com.santiago.base.core.config;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.introspect.AnnotatedMember;
import com.fasterxml.jackson.databind.introspect.JacksonAnnotationIntrospector;
import com.fasterxml.jackson.databind.util.NameTransformer;
import com.santiago.base.core.pagination.dto.PaginatedResponseDTO;
import com.santiago.base.modules.tasks.dto.ResponseTaskDTO;
import com.santiago.base.modules.users.dto.ResponseUserDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;

import java.time.Duration;
import java.util.Map;

@Configuration
@EnableCaching
public class CacheConfig {

    @Value("${cache.ttl.single:600000}")
    private long singleItemTtlMs;

    @Value("${cache.ttl.list:300000}")
    private long listTtlMs;

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory, ObjectMapper objectMapper) {
        ObjectMapper cacheMapper = objectMapper.copy()
                .setAnnotationIntrospector(new JacksonAnnotationIntrospector() {
                    @Override
                    public NameTransformer findUnwrappingNameTransformer(AnnotatedMember member) {
                        return null;
                    }
                });
        var types = cacheMapper.getTypeFactory();
        Duration singleTtl = Duration.ofMillis(singleItemTtlMs);
        Duration listTtl = Duration.ofMillis(listTtlMs);

        Map<String, RedisCacheConfiguration> cacheConfigs = Map.of(
                CacheNames.USERS, buildCacheConfig(cacheMapper, types.constructType(ResponseUserDTO.class), singleTtl),
                CacheNames.USERS_LIST, buildCacheConfig(cacheMapper,
                        types.constructParametricType(PaginatedResponseDTO.class, ResponseUserDTO.class), listTtl),
                CacheNames.TASKS, buildCacheConfig(cacheMapper, types.constructType(ResponseTaskDTO.class), singleTtl),
                CacheNames.TASKS_LIST, buildCacheConfig(cacheMapper,
                        types.constructParametricType(PaginatedResponseDTO.class, ResponseTaskDTO.class), listTtl)
        );

        return RedisCacheManager.builder(connectionFactory)
                .disableCreateOnMissingCache()
                .withInitialCacheConfigurations(cacheConfigs)
                .build();
    }

    private RedisCacheConfiguration buildCacheConfig(ObjectMapper mapper, JavaType type, Duration ttl) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith("base:cache:v2:")
                .entryTtl(ttl)
                .disableCachingNullValues()
                .serializeValuesWith(
                        RedisSerializationContext.SerializationPair.fromSerializer(
                                new Jackson2JsonRedisSerializer<>(mapper, type))
                );
    }
}
