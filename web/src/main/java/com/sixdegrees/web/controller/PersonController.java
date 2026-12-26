package com.sixdegrees.web.controller;

import com.sixdegrees.sdk.dto.PersonDto;
import com.sixdegrees.sdk.request.PersonRequest;
import com.sixdegrees.sdk.service.PersonService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/persons")
public class PersonController {

    private final PersonService personService;

    public PersonController(PersonService personService) {
        this.personService = personService;
    }

    @GetMapping
    public List<PersonDto> list(@RequestParam(required = false) String keyword) {
        return personService.list(keyword);
    }

    @GetMapping("/{id}")
    public PersonDto get(@PathVariable Long id) {
        return personService.get(id);
    }

    @PostMapping
    public ResponseEntity<PersonDto> create(@Valid @RequestBody PersonRequest request) {
        PersonDto created = personService.create(request.getName(), request.getBio());
        return ResponseEntity
                .created(URI.create("/api/persons/" + created.getId()))
                .body(created);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        personService.delete(id);
    }
}
