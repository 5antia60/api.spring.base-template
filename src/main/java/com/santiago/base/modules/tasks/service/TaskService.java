package com.santiago.base.modules.tasks.service;

import com.santiago.base.core.config.CacheNames;
import com.santiago.base.core.exceptions.ResourceNotFoundException;
import com.santiago.base.core.event.DomainEvent;
import com.santiago.base.core.pagination.dto.PaginatedResponseDTO;
import com.santiago.base.core.pagination.service.PaginationService;
import com.santiago.base.core.security.UserSessionModel;
import com.santiago.base.modules.tasks.dto.CreateTaskDTO;
import com.santiago.base.modules.tasks.dto.ResponseTaskDTO;
import com.santiago.base.modules.tasks.dto.UpdateTaskDTO;
import com.santiago.base.modules.tasks.entity.Task;
import com.santiago.base.core.event.EventType;
import com.santiago.base.modules.tasks.model.TaskStatus;
import com.santiago.base.modules.tasks.repository.TaskRepository;
import com.santiago.base.modules.users.entity.User;
import com.santiago.base.modules.users.model.UserRole;
import com.santiago.base.modules.users.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TaskService {

    private static final String CAN_ACCESS_TASK =
            "hasRole('ADMIN') or @taskRepository.existsByIdAndUserId(#id, principal.id)";

    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final PaginationService paginationService;
    private final ApplicationEventPublisher eventPublisher;

    public PaginatedResponseDTO<ResponseTaskDTO> baseFindAll(Long userId, Pageable pageable, UserSessionModel requestUser) {
        if (userId == null && requestUser.getRole() == UserRole.ADMIN) {
            return findAll(pageable);
        }

        Long targetUserId = userId != null ? userId : requestUser.getId();

        if (!requestUser.canAccessUser(targetUserId)) {
            throw new AccessDeniedException("error.accessDenied");
        }

        return findByUserId(targetUserId, pageable);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Cacheable(
            value = CacheNames.TASKS_LIST,
            key = "#pageable.pageNumber + ':' + #pageable.pageSize + ':' + #pageable.sort"
    )
    @Transactional(readOnly = true)
    public PaginatedResponseDTO<ResponseTaskDTO> findAll(Pageable pageable) {
        return paginationService.build(
                taskRepository.findAll(pageable),
                this::convertToResponseTaskDTO
        );
    }

    @PreAuthorize("hasRole('ADMIN') or principal.id == #userId")
    @Cacheable(
            value = CacheNames.TASKS_LIST,
            key = "#userId + ':' + #pageable.pageNumber + ':' + #pageable.pageSize + ':' + #pageable.sort"
    )
    @Transactional(readOnly = true)
    public PaginatedResponseDTO<ResponseTaskDTO> findByUserId(Long userId, Pageable pageable) {
        return paginationService.build(
                taskRepository.findByUserId(userId, pageable),
                this::convertToResponseTaskDTO
        );
    }

    @PreAuthorize(CAN_ACCESS_TASK)
    @Cacheable(value = CacheNames.TASKS, key = "#id")
    @Transactional(readOnly = true)
    public ResponseTaskDTO findById(Long id) {
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("task.notFound", id));
        return convertToResponseTaskDTO(task);
    }

    @PreAuthorize("hasRole('ADMIN') or principal.id == #dto.userId")
    @CacheEvict(value = CacheNames.TASKS_LIST, allEntries = true)
    @Transactional
    public ResponseTaskDTO create(CreateTaskDTO dto) {
        User user = userRepository.findById(dto.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("user.notFound", dto.getUserId()));

        Task task = convertToEntity(dto);
        task.setUser(user);

        Task newTask = taskRepository.save(task);
        eventPublisher.publishEvent(new DomainEvent<>(EventType.CREATED_TASK, newTask));
        return convertToResponseTaskDTO(newTask);
    }

    @PreAuthorize(CAN_ACCESS_TASK)
    @Caching(
            put = @CachePut(value = CacheNames.TASKS, key = "#result.id"),
            evict = @CacheEvict(value = CacheNames.TASKS_LIST, allEntries = true)
    )
    @Transactional
    public ResponseTaskDTO update(Long id, CreateTaskDTO dto) {
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("task.notFound", id));

        task.setTitle(dto.getTitle());
        task.setDescription(dto.getDescription());
        task.setStatus(dto.getStatus());

        Task updatedTask = taskRepository.save(task);
        eventPublisher.publishEvent(new DomainEvent<>(EventType.UPDATED_TASK, updatedTask));
        return convertToResponseTaskDTO(updatedTask);
    }

    @PreAuthorize(CAN_ACCESS_TASK)
    @Caching(
            put = @CachePut(value = CacheNames.TASKS, key = "#result.id"),
            evict = @CacheEvict(value = CacheNames.TASKS_LIST, allEntries = true)
    )
    @Transactional
    public ResponseTaskDTO partialUpdate(Long id, UpdateTaskDTO dto) {
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("task.notFound", id));

        if (dto.getTitle() != null) {
            task.setTitle(dto.getTitle());
        }

        if (dto.getDescription() != null) {
            task.setDescription(dto.getDescription());
        }

        if (dto.getStatus() != null) {
            task.setStatus(dto.getStatus());
        }

        Task updatedTask = taskRepository.save(task);
        eventPublisher.publishEvent(new DomainEvent<>(EventType.UPDATED_TASK, updatedTask));
        return convertToResponseTaskDTO(updatedTask);
    }

    @Caching(
            put = @CachePut(value = CacheNames.TASKS, key = "#result.id"),
            evict = @CacheEvict(value = CacheNames.TASKS_LIST, allEntries = true)
    )
    @Transactional
    public ResponseTaskDTO activate(Long id, UserSessionModel requestUser) {
        if (requestUser.getRole() != UserRole.ADMIN) {
            throw new AccessDeniedException("task.accessDenied.activate");
        }

        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("task.notFound", id));

        task.setIsActive(true);
        Task updatedTask = taskRepository.save(task);
        return this.convertToResponseTaskDTO(updatedTask);
    }

    @Caching(
            put = @CachePut(value = CacheNames.TASKS, key = "#result.id"),
            evict = @CacheEvict(value = CacheNames.TASKS_LIST, allEntries = true)
    )
    @Transactional
    public ResponseTaskDTO deactivate(Long id, UserSessionModel requestUser) {
        if (requestUser.getRole() != UserRole.ADMIN) {
            throw new AccessDeniedException("task.accessDenied.deactivate");
        }

        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("task.notFound", id));

        task.setIsActive(false);
        Task updatedTask = taskRepository.save(task);
        return this.convertToResponseTaskDTO(updatedTask);
    }

    @Caching(evict = {
            @CacheEvict(value = CacheNames.TASKS, key = "#id"),
            @CacheEvict(value = CacheNames.TASKS_LIST, allEntries = true)
    })
    @Transactional
    public void delete(Long id) {
        Task deletedTask = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("task.notFound", id));

        eventPublisher.publishEvent(new DomainEvent<>(EventType.DELETED_TASK, deletedTask));
        taskRepository.delete(deletedTask);
    }

    private ResponseTaskDTO convertToResponseTaskDTO(Task task) {
        return new ResponseTaskDTO(task);
    }

    private Task convertToEntity(CreateTaskDTO dto) {
        Task task = new Task();
        task.setTitle(dto.getTitle());
        task.setDescription(dto.getDescription());
        task.setStatus(dto.getStatus() != null ? dto.getStatus() : TaskStatus.PENDING);
        return task;
    }
}
