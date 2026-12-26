package com.sixdegrees.sdk.service;

import com.sixdegrees.sdk.dto.PersonDto;

import java.util.List;

public interface PersonService {

    List<PersonDto> list(String keyword);

    PersonDto get(Long id);

    PersonDto create(String name, String bio);

    void delete(Long id);
}
