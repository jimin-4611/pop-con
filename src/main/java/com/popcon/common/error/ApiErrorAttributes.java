package com.popcon.common.error;

import jakarta.servlet.RequestDispatcher;
import org.springframework.beans.TypeMismatchException;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.boot.web.servlet.error.DefaultErrorAttributes;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * [공통] /api/** 오류 본문을 앱 형식 {"message"}로 맞춘다.
 *
 * 각 컨트롤러·어드바이스가 잡지 않은 예외는 Spring이 /error로 넘기고, 그때 본문은 이 클래스가 만든다
 * (깨진 JSON 본문, 형식이 틀린 파라미터, 빠진 파라미터·파트, ResponseStatusException, 처리 중 오류 등).
 * Spring 기본 본문(timestamp·error·path, UTC 시각)에는 message가 없어 화면이 안내 문구를 보여 주지 못했다.
 *
 * - ResponseStatusException은 코드에 적은 reason을 그대로 쓴다 (앱이 쓴 한국어 안내).
 * - 그 밖에는 예외 종류·상태 코드로 정한 문구만 쓴다. 예외 메시지(내부 클래스명, "For input string" 등)는 내보내지 않는다.
 * - 없는 API 주소(NoResourceFoundException 등)의 404는 Spring 기본 본문을 그대로 둔다.
 *   화면(frontend/src/api/http.ts isEndpointMissing)이 message 없는 404로 "이 서버에서 꺼진 기능"을 구분한다.
 * - 화면 주소(/api 밖)의 오류는 기본 동작 그대로다.
 */
@Component
public class ApiErrorAttributes extends DefaultErrorAttributes {

    private static final String API_PREFIX = "/api/";

    @Override
    public Map<String, Object> getErrorAttributes(WebRequest webRequest, ErrorAttributeOptions options) {
        Object path = webRequest.getAttribute(RequestDispatcher.ERROR_REQUEST_URI, RequestAttributes.SCOPE_REQUEST);
        Throwable error = getError(webRequest);
        if (!(path instanceof String p) || !p.startsWith(API_PREFIX) || isUnknownEndpoint(error)) {
            return super.getErrorAttributes(webRequest, options);
        }
        Object code = webRequest.getAttribute(RequestDispatcher.ERROR_STATUS_CODE, RequestAttributes.SCOPE_REQUEST);
        int status = code instanceof Integer value ? value : HttpStatus.INTERNAL_SERVER_ERROR.value();
        return new LinkedHashMap<>(Map.of("message", messageFor(error, status)));
    }

    private static boolean isUnknownEndpoint(Throwable error) {
        return error instanceof NoResourceFoundException || error instanceof NoHandlerFoundException;
    }

    /** 사용자에게 보여 줄 한국어 문구. 예외 메시지는 쓰지 않는다 (ResponseStatusException의 reason만 예외) */
    static String messageFor(Throwable error, int status) {
        if (error instanceof ResponseStatusException rse && StringUtils.hasText(rse.getReason())) {
            return rse.getReason();
        }
        if (error instanceof HttpMessageNotReadableException) {
            return "요청 내용을 읽을 수 없어요. 입력 형식을 확인해 주세요.";
        }
        if (error instanceof MethodArgumentTypeMismatchException mismatch) {
            return formatMessage(mismatch.getName());
        }
        if (error instanceof TypeMismatchException mismatch) {
            return formatMessage(mismatch.getPropertyName());
        }
        if (error instanceof MissingServletRequestParameterException missing) {
            return "'" + missing.getParameterName() + "' 값이 빠졌어요.";
        }
        if (error instanceof MissingServletRequestPartException missing) {
            return "'" + missing.getRequestPartName() + "' 파일이 빠졌어요.";
        }
        if (error instanceof BindException bind) {
            FieldError field = bind.getFieldError();
            if (field != null && field.isBindingFailure()) {
                return formatMessage(field.getField());
            }
            return "입력값을 확인해 주세요.";
        }
        if (error instanceof HandlerMethodValidationException) {
            return "입력값을 확인해 주세요.";
        }
        if (error instanceof MaxUploadSizeExceededException) {
            return "파일이 너무 커요.";
        }
        if (error instanceof HttpRequestMethodNotSupportedException) {
            return "지원하지 않는 요청 방식이에요.";
        }
        if (error instanceof HttpMediaTypeNotSupportedException) {
            return "지원하지 않는 요청 형식이에요.";
        }
        if (error instanceof HttpMediaTypeNotAcceptableException) {
            return "요청한 응답 형식을 줄 수 없어요.";
        }
        return messageForStatus(status);
    }

    private static String formatMessage(String name) {
        return StringUtils.hasText(name) ? "'" + name + "' 값의 형식이 올바르지 않아요." : "입력 형식을 확인해 주세요.";
    }

    private static String messageForStatus(int status) {
        HttpStatus known = HttpStatus.resolve(status);
        if (known == null) {
            return status >= 500 ? serverError() : "요청을 처리할 수 없어요.";
        }
        return switch (known) {
            case BAD_REQUEST -> "입력값을 확인해 주세요.";
            case UNAUTHORIZED -> "로그인이 필요해요.";
            case FORBIDDEN -> "권한이 없어요.";
            case NOT_FOUND -> "요청한 정보를 찾을 수 없어요.";
            case CONFLICT -> "지금은 처리할 수 없는 요청이에요. 새로고침한 뒤 다시 시도해 주세요.";
            case PAYLOAD_TOO_LARGE -> "파일이 너무 커요.";
            case TOO_MANY_REQUESTS -> "요청이 너무 많아요. 잠시 후 다시 시도해 주세요.";
            default -> known.is5xxServerError() ? serverError() : "요청을 처리할 수 없어요.";
        };
    }

    private static String serverError() {
        return "요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.";
    }
}
