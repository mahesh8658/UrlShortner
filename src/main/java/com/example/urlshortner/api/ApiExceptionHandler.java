package com.example.urlshortner.api;

import com.example.urlshortner.service.ResourceNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ResourceNotFoundException.class)
    public ErrorResponse notFound(ResourceNotFoundException exception, HttpServletRequest request) {
        return ErrorResponse.of(404, "Not Found", exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ErrorResponse workflowNotFound(NoSuchElementException exception, HttpServletRequest request) {
        return ErrorResponse.of(404, "Not Found", exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ErrorResponse invalidWorkflowState(IllegalStateException exception, HttpServletRequest request) {
        return ErrorResponse.of(409, "Conflict", exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ErrorResponse badRequest(IllegalArgumentException exception, HttpServletRequest request) {
        return ErrorResponse.of(400, "Bad Request", exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ErrorResponse validation(MethodArgumentNotValidException exception, HttpServletRequest request) {
        var message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst().map(error -> error.getDefaultMessage()).orElse("request validation failed");
        return ErrorResponse.of(400, "Bad Request", message, request.getRequestURI());
    }

    @ExceptionHandler(Exception.class)
    public ErrorResponse internal(Exception exception, HttpServletRequest request) {
        return ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR.value(), "Internal Server Error",
                "request could not be completed", request.getRequestURI());
    }
}
