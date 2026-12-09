package com.dnu.sfm.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the Help page - the built-in user manual.
 * <p>
 * The page documents every section of the application (Home, Accounts,
 * Transfers, Inflation Charts) and is available in English and Ukrainian.
 * The language follows the application locale (the language menu in the
 * navbar or the {@code ?lang=uk} / {@code ?lang=en} request parameter),
 * exactly like every other page of the app.
 */
@Controller
public class HelpController {

    /**
     * Renders the user manual page ({@code src/main/resources/templates/help.html}).
     */
    @GetMapping({"/help", "/user-manual"})
    public String help() {
        return "help";
    }
}
