package com.dapnaecal.api.domain.todo.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.sse.service.SseNotificationService;
import com.dapnaecal.api.domain.todo.entity.Todo;
import com.dapnaecal.api.domain.todo.repository.TodoRepository;
import com.dapnaecal.api.domain.user.entity.User;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "Todo", description = "할 일 체크리스트 CRUD")
@RestController
@RequestMapping("/api/v1/todos")
@RequiredArgsConstructor
public class TodoController {

    private final TodoRepository todoRepository;
    private final UserRepository userRepository;
    private final SseNotificationService sseNotificationService;

    public record TodoDto(Long id, String title, LocalDate dueDate, boolean completed, String priority) {}

    public record CreateTodoRequest(@NotBlank String title, LocalDate dueDate, String priority) {}

    @Operation(summary = "할 일 목록 조회")
    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<List<TodoDto>> list(@AuthenticationPrincipal UserPrincipal principal) {
        List<TodoDto> list = todoRepository.findByUserIdOrderByCompletedAscIdDesc(principal.userId())
                .stream()
                .map(t -> new TodoDto(t.getId(), t.getTitle(), t.getDueDate(), t.isCompleted(), t.getPriority()))
                .toList();
        return ApiResponse.ok(list);
    }

    @Operation(summary = "할 일 추가")
    @PostMapping
    @Transactional
    public ApiResponse<TodoDto> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateTodoRequest req
    ) {
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));
        Todo saved = todoRepository.save(Todo.builder()
                .user(user)
                .title(req.title().trim())
                .dueDate(req.dueDate())
                .priority(req.priority() != null ? req.priority() : "MEDIUM")
                .build());
        sseNotificationService.pushToast(principal.userId(), "success", "할 일 '" + saved.getTitle() + "'이 추가되었습니다.");
        sseNotificationService.pushSync(principal.userId(), "todos");
        return ApiResponse.ok(new TodoDto(saved.getId(), saved.getTitle(), saved.getDueDate(), saved.isCompleted(), saved.getPriority()));
    }

    @Operation(summary = "할 일 완료 토글")
    @PatchMapping("/{id}/toggle")
    @Transactional
    public ApiResponse<Boolean> toggle(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        Todo todo = todoRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("할 일을 찾을 수 없습니다."));
        if (!todo.getUser().getId().equals(principal.userId())) {
            throw BusinessException.forbidden("권한이 없습니다.");
        }
        todo.toggleCompleted();
        sseNotificationService.pushToast(
                principal.userId(),
                todo.isCompleted() ? "success" : "info",
                todo.isCompleted() ? "할 일 '" + todo.getTitle() + "' 완료!" : "할 일 '" + todo.getTitle() + "' 미완료로 변경됨"
        );
        sseNotificationService.pushSync(principal.userId(), "todos");
        return ApiResponse.ok(todo.isCompleted());
    }

    @Operation(summary = "할 일 삭제")
    @DeleteMapping("/{id}")
    @Transactional
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        Todo todo = todoRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("할 일을 찾을 수 없습니다."));
        if (!todo.getUser().getId().equals(principal.userId())) {
            throw BusinessException.forbidden("권한이 없습니다.");
        }
        todoRepository.delete(todo);
        return ApiResponse.ok();
    }
}
