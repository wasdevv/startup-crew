package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.web.view.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.ModelAndView;

@ControllerAdvice
public final class ErrorAdvice {

    private final Problems problems;

    public ErrorAdvice(Problems problems) {
        this.problems = problems;
    }

    @ExceptionHandler({NotFoundException.class, MethodArgumentTypeMismatchException.class})
    public ModelAndView notFound() {
        return new ModelAndView("error/404", HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(DomainException.class)
    public ModelAndView refused(DomainException problem) {
        return refused(HttpStatus.UNPROCESSABLE_ENTITY, problems.describe(problem));
    }

    @ExceptionHandler(MultipartException.class)
    public ModelAndView upload() {
        return refused(HttpStatus.PAYLOAD_TOO_LARGE, problems.text("error.upload.too_large"));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ModelAndView missingFile() {
        return refused(HttpStatus.BAD_REQUEST, problems.text("error.upload.empty"));
    }

    private static ModelAndView refused(HttpStatus status, String text) {
        ModelAndView page = new ModelAndView("error/problem", status);
        page.addObject("problem", text);
        return page;
    }
}
