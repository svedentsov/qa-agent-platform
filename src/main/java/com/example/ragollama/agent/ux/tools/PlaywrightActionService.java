package com.example.ragollama.agent.ux.tools;

import com.microsoft.playwright.Page;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class PlaywrightActionService {

    public void goTo(Page page, String url) {
        log.debug("Playwright: навигация на URL '{}'", url);
        page.navigate(url);
    }

    public void click(Page page, String selector) {
        log.debug("Playwright: клик по селектору '{}'", selector);
        page.locator(selector).click();
    }

    public void fill(Page page, String selector, String text) {
        log.debug("Playwright: ввод текста в '{}'", selector);
        page.locator(selector).fill(text);
    }

    public void assertText(Page page, String selector, String text) {
        log.debug("Playwright: проверка текста '{}' в '{}'", text, selector);
        String content = page.locator(selector).textContent();
        if (!content.contains(text)) {
            throw new AssertionError(String.format("Assertion failed: Element '%s' does not contain text '%s'. Actual: '%s'", selector, text, content));
        }
    }

    public String getDom(Page page) {
        log.debug("Playwright: получение DOM...");
        return page.locator("body").innerHTML();
    }
}
