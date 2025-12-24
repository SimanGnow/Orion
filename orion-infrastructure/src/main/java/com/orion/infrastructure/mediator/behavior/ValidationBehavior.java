package com.orion.infrastructure.mediator.behavior;

import com.orion.core.application.Request;
import com.orion.core.application.mediator.PipelineBehavior;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class ValidationBehavior implements PipelineBehavior<Request, Object> {

    private final Validator validator;

    @Override
    public Object handle(Request request, Next<Request, Object> next) {
        Class<? extends Request> clazz = request.getClass();

        if (clazz.isAnnotationPresent(Validated.class)) {
            Set<ConstraintViolation<Request>> violations = validator.validate(request);
            if (!violations.isEmpty()) {
                // 组合所有错误 -> 字段:消息
                Map<String, String> errors = violations.stream()
                        .collect(Collectors.toMap(
                                vv -> vv.getPropertyPath().toString(),
                                ConstraintViolation::getMessage,
                                (a, b) -> a  // 重复字段保留第一条
                        ));

                throw new IllegalArgumentException("参数校验失败: " + errors);
            }
        }
        return next.invoke(request);
    }
}
