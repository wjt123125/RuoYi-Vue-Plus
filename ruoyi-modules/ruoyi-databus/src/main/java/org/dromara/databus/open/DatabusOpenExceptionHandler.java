package org.dromara.databus.open;

import jakarta.servlet.http.HttpServletRequest;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.controller.DatabusOpenController;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * 开放接口异常处理：把异常落到真实 HTTP 状态，而不是统一 200 + R.fail。
 * <p>
 * 过滤器内的鉴权异常已单独处理；进入控制器后抛出的异常由本处理器接管。
 * 业务校验（入参缺失、文件不存在等）统一 400，开放平台自身的错误码
 * （{@link OpenApiException} 的 401/403/404/429）按原状态返回。
 * <p>
 * 只作用于 {@link DatabusOpenController}，避免改动平台内部接口原有的响应契约。
 * 处理后的错误信息写入请求属性，供过滤器在写入审计记录时取用。
 *
 * @author databus
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = DatabusOpenController.class)
public class DatabusOpenExceptionHandler {

    @ExceptionHandler(OpenApiException.class)
    public ResponseEntity<R<Void>> handle(OpenApiException e, HttpServletRequest request) {
        return fail(request, e.getStatus(), e.getMessage());
    }

    @ExceptionHandler(ServiceException.class)
    public ResponseEntity<R<Void>> handleService(ServiceException e, HttpServletRequest request) {
        return fail(request, HttpStatus.BAD_REQUEST.value(), e.getMessage());
    }

    /**
     * 请求体 Bean 校验失败（{@code @Valid}）；{@link org.springframework.web.bind.MethodArgumentNotValidException}
     * 是 {@link BindException} 的子类，一并覆盖。
     */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<R<Void>> handleValidation(BindException e, HttpServletRequest request) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError == null ? "请求参数不合法" : fieldError.getDefaultMessage();
        return fail(request, HttpStatus.BAD_REQUEST.value(), message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<R<Void>> handleUnreadable(HttpMessageNotReadableException e, HttpServletRequest request) {
        return fail(request, HttpStatus.BAD_REQUEST.value(), "请求体不是合法的 JSON");
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<R<Void>> handleMissingPart(MissingServletRequestPartException e, HttpServletRequest request) {
        return fail(request, HttpStatus.BAD_REQUEST.value(), "缺少文件参数：" + e.getRequestPartName());
    }

    private ResponseEntity<R<Void>> fail(HttpServletRequest request, int status, String message) {
        request.setAttribute(DatabusOpenAuthFilter.ERROR_MSG_ATTR, message);
        return ResponseEntity.status(status).body(R.fail(status, message));
    }

}
