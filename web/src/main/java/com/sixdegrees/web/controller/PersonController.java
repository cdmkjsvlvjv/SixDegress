package com.sixdegrees.web.controller;

import com.sixdegrees.sdk.dto.PersonDto;
import com.sixdegrees.sdk.request.PersonRequest;
import com.sixdegrees.sdk.result.Result;
import com.sixdegrees.sdk.service.PersonService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/persons")
public class PersonController {

    private final PersonService personService;

    public PersonController(PersonService personService) {
        this.personService = personService;
    }

    @GetMapping
    public Result<List<PersonDto>> list(@RequestParam(required = false) String keyword) {
        return Result.success(personService.list(keyword));
    }

    @GetMapping("/{id}")
    public Result<PersonDto> get(@PathVariable Long id) {
        return Result.success(personService.get(id));
    }

    @PostMapping
    public Result<PersonDto> create(@Valid @RequestBody PersonRequest request) {
        return Result.success(personService.create(request.getName(), request.getBio()));
    }

    @DeleteMapping("/{id}")
    public Result<Map<String, Object>> delete(@PathVariable Long id) {
        personService.delete(id);
        return Result.success(Collections.<String, Object>emptyMap());
    }
}
