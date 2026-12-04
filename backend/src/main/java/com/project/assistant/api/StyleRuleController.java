package com.project.assistant.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.style.StyleStore;

/** 계약의 style 태그 */
@RestController
public class StyleRuleController {

	public record RuleList(List<StyleStore.Rule> items, long total) {
	}

	public record RuleUpdate(String text, Boolean active) {
	}

	private final StyleStore store;

	public StyleRuleController(StyleStore store) {
		this.store = store;
	}

	@GetMapping("/api/style-rules")
	public RuleList list() {
		List<StyleStore.Rule> items = store.list();
		return new RuleList(items, items.size());
	}

	@PutMapping("/api/style-rules/{id}")
	public StyleStore.Rule update(@PathVariable long id, @RequestBody RuleUpdate body) {
		return store.update(id, body.text(), body.active());
	}

	@DeleteMapping("/api/style-rules/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable long id) {
		store.delete(id);
	}

}
