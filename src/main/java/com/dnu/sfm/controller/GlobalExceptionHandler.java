package com.dnu.sfm.controller;

import com.dnu.sfm.i18n.UserMessages;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.format.DateTimeParseException;

@ControllerAdvice
public class GlobalExceptionHandler {

    private final UserMessages messages;

    public GlobalExceptionHandler(UserMessages messages) {
        this.messages = messages;
    }

    @ExceptionHandler(IllegalStateException.class)
    public String handleIllegalStateException(IllegalStateException ex, RedirectAttributes redirectAttributes) {
        // Service-layer messages are plain English; localize the known ones at display time.
        redirectAttributes.addFlashAttribute("errorMessage", messages.translate(ex.getMessage()));
        return "redirect:/accounts";
    }

    /**
     * A request parameter could not be converted to its expected type
     * (e.g. a malformed AccountOperation enum value in the update forms).
     * Without this handler Spring MVC would render a raw whitelabel 500 page.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public String handleTypeMismatch(MethodArgumentTypeMismatchException ex, RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage",
                messages.get("err.param.typeMismatch", ex.getValue(), ex.getName()));
        return "redirect:/accounts";
    }

    /**
     * Safety net for unparsed dates reaching the web layer; the NBU inflation
     * controller already catches this locally for friendlier in-page messaging.
     */
    @ExceptionHandler(DateTimeParseException.class)
    public String handleDateParse(DateTimeParseException ex, RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage",
                messages.get("err.date.format"));
        return "redirect:/inflation/nbu/monthly";
    }

    /**
     * Concurrent modification detected via JPA optimistic locking (@Version on
     * Account): another operation updated the same row first. Shown as a normal
     * flash message instead of a 500.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public String handleConcurrentModification(OptimisticLockingFailureException ex,
                                               RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage",
                messages.get("err.concurrentModification"));
        return "redirect:/accounts";
    }
}
