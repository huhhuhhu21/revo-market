package com.revo.backend.common.exception;

import com.revo.backend.common.api.ApiErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusinessException(
            BusinessException ex,
            HttpServletRequest request
    ) {
        ErrorCode errorCode = ex.getErrorCode();
        String requestId = getRequestId(request);

        ApiErrorResponse response = ApiErrorResponse.of(
                errorCode.name(),
                ex.getMessage(),
                List.of(),
                requestId
        );

        return ResponseEntity
                .status(errorCode.getHttpStatus())
                .header("X-Request-ID", requestId)
                .body(response);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidationException(
            MethodArgumentNotValidException ex,
            HttpServletRequest request
    ) {
        List<ApiErrorResponse.FieldErrorDetail> details = new ArrayList<>();
        ex.getBindingResult()
                .getFieldErrors()
                .forEach(error -> details.add(new ApiErrorResponse.FieldErrorDetail(
                        error.getField(),
                        error.getDefaultMessage() == null
                                ? "Giá trị không hợp lệ."
                                : error.getDefaultMessage()
                )));
        ex.getBindingResult()
                .getGlobalErrors()
                .forEach(error -> details.add(new ApiErrorResponse.FieldErrorDetail(
                        error.getObjectName(),
                        error.getDefaultMessage() == null
                                ? "Giá trị không hợp lệ."
                                : error.getDefaultMessage()
                )));

        return buildErrorResponse(ErrorCode.VALIDATION_ERROR, details, request);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodValidationException(
            HandlerMethodValidationException ex,
            HttpServletRequest request
    ) {
        return buildErrorResponse(ErrorCode.VALIDATION_ERROR, List.of(), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidJson(
            HttpMessageNotReadableException ex,
            HttpServletRequest request
    ) {
        return buildErrorResponse(ErrorCode.VALIDATION_ERROR, List.of(), request);
    }

    /**
     * Ánh xạ lỗi ép kiểu path/query parameter về mã lỗi miền tương ứng của từng tham số.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex,
            HttpServletRequest request
    ) {
        String paramName = ex.getName();
        ErrorCode errorCode = resolveParameterErrorCode(paramName);
        List<ApiErrorResponse.FieldErrorDetail> details =
                errorCode == ErrorCode.VALIDATION_ERROR && paramName != null && !paramName.isBlank()
                        ? List.of(new ApiErrorResponse.FieldErrorDetail(
                                paramName,
                                "Giá trị tham số không hợp lệ."
                        ))
                        : List.of();

        return buildErrorResponse(errorCode, details, request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingRequestParam(
            MissingServletRequestParameterException ex,
            HttpServletRequest request
    ) {
        String paramName = ex.getParameterName();
        ErrorCode errorCode = resolveParameterErrorCode(paramName);
        List<ApiErrorResponse.FieldErrorDetail> details =
                errorCode == ErrorCode.VALIDATION_ERROR && paramName != null && !paramName.isBlank()
                        ? List.of(new ApiErrorResponse.FieldErrorDetail(
                                paramName,
                                "Thiếu tham số bắt buộc."
                        ))
                        : List.of();

        return buildErrorResponse(errorCode, details, request);
    }

    @ExceptionHandler(MissingPathVariableException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingPathVariable(
            MissingPathVariableException ex,
            HttpServletRequest request
    ) {
        return buildErrorResponse(ErrorCode.VALIDATION_ERROR, List.of(), request);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleMaxUploadSizeExceeded(
            MaxUploadSizeExceededException ex,
            HttpServletRequest request
    ) {
        ErrorCode errorCode = isVideoUploadRequest(request)
                ? ErrorCode.VIDEO_TOO_LARGE
                : ErrorCode.IMAGE_TOO_LARGE;
        return buildErrorResponse(errorCode, List.of(), request);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingFile(
            MissingServletRequestPartException ex,
            HttpServletRequest request
    ) {
        ErrorCode errorCode = isVideoUploadRequest(request)
                ? ErrorCode.INVALID_VIDEO
                : ErrorCode.INVALID_IMAGE;
        return buildErrorResponse(errorCode, List.of(), request);
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiErrorResponse> handleMultipartException(
            MultipartException ex,
            HttpServletRequest request
    ) {
        ErrorCode errorCode = isVideoUploadRequest(request)
                ? ErrorCode.INVALID_VIDEO
                : ErrorCode.INVALID_IMAGE;
        return buildErrorResponse(errorCode, List.of(), request);
    }

    private static boolean isVideoUploadRequest(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String uri = request.getRequestURI();
        return uri != null && uri.endsWith("/api/v1/media/videos");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotAllowed(
            HttpRequestMethodNotSupportedException ex,
            HttpServletRequest request
    ) {
        return buildErrorResponse(ErrorCode.METHOD_NOT_ALLOWED, List.of(), request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleUnsupportedMediaType(
            HttpMediaTypeNotSupportedException ex,
            HttpServletRequest request
    ) {
        return buildErrorResponse(ErrorCode.UNSUPPORTED_MEDIA_TYPE, List.of(), request);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiErrorResponse> handleResourceNotFound(
            Exception ex,
            HttpServletRequest request
    ) {
        return buildErrorResponse(ErrorCode.RESOURCE_NOT_FOUND, List.of(), request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(
            AccessDeniedException ex,
            HttpServletRequest request
    ) {
        return buildErrorResponse(ErrorCode.FORBIDDEN, List.of(), request);
    }

    /**
     * Bắt vi phạm ràng buộc CSDL chưa xử lý ở tầng service mà không để lộ chi tiết SQL/constraint.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleDataIntegrityViolation(
            DataIntegrityViolationException ex,
            HttpServletRequest request
    ) {
        String requestId = getRequestId(request);
        log.warn("Data integrity violation [requestId={}]", requestId, ex);
        return buildErrorResponse(ErrorCode.DATA_CONFLICT, List.of(), request);
    }

    /**
     * Catch-all: chỉ ghi log phía server gắn requestId, tuyệt đối không trả ex.getMessage() ra client.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpectedException(
            Exception ex,
            HttpServletRequest request
    ) {
        String requestId = getRequestId(request);
        log.error("Unhandled exception [requestId={}]", requestId, ex);
        return buildErrorResponse(ErrorCode.INTERNAL_SERVER_ERROR, List.of(), request);
    }

    private static ErrorCode resolveParameterErrorCode(String paramName) {
        if (paramName == null) {
            return ErrorCode.VALIDATION_ERROR;
        }
        return switch (paramName) {
            case "page", "size" -> ErrorCode.INVALID_PAGINATION;
            case "limit" -> ErrorCode.INVALID_LIMIT;
            case "userId" -> ErrorCode.INVALID_USER_ID;
            case "orderId" -> ErrorCode.INVALID_ORDER_ID;
            default -> ErrorCode.VALIDATION_ERROR;
        };
    }

    private ResponseEntity<ApiErrorResponse> buildErrorResponse(
            ErrorCode errorCode,
            List<ApiErrorResponse.FieldErrorDetail> details,
            HttpServletRequest request
    ) {
        String requestId = getRequestId(request);
        ApiErrorResponse response = ApiErrorResponse.of(
                errorCode.name(),
                errorCode.getDefaultMessage(),
                details,
                requestId
        );

        return ResponseEntity
                .status(errorCode.getHttpStatus())
                .header("X-Request-ID", requestId)
                .body(response);
    }

    private String getRequestId(HttpServletRequest request) {
        Object value = request.getAttribute("requestId");

        if (value instanceof String id && !id.isBlank()) {
            return id;
        }

        String id = "req-" + UUID.randomUUID();
        request.setAttribute("requestId", id);
        return id;
    }
}
