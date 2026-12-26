package com.sixdegrees.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.sixdegrees.mapper.PersonMapper;
import com.sixdegrees.repository.entity.Person;
import com.sixdegrees.sdk.dto.PersonDto;
import com.sixdegrees.sdk.exception.PersonNotFoundException;
import com.sixdegrees.sdk.service.PersonService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class PersonServiceImpl implements PersonService {

    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_BIO_LENGTH = 500;

    private final PersonMapper personMapper;

    public PersonServiceImpl(PersonMapper personMapper) {
        this.personMapper = personMapper;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PersonDto> list(String keyword) {
        LambdaQueryWrapper<Person> query = Wrappers.lambdaQuery();
        if (keyword != null && !keyword.trim().isEmpty()) {
            query.apply("LOWER(name) LIKE CONCAT('%', LOWER({0}), '%')", keyword.trim());
        }
        query.orderByDesc(Person::getId);

        List<Person> persons = personMapper.selectList(query);
        return persons.stream().map(this::toDto).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public PersonDto get(Long id) {
        Person person = personMapper.selectById(id);
        if (person == null) {
            throw new PersonNotFoundException(id);
        }
        return toDto(person);
    }

    @Override
    @Transactional
    public PersonDto create(String name, String bio) {
        Person person = new Person(normalizeName(name), normalizeBio(bio));
        personMapper.insert(person);
        return toDto(person);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        if (personMapper.deleteById(id) == 0) {
            throw new PersonNotFoundException(id);
        }
    }

    private PersonDto toDto(Person person) {
        return new PersonDto(
                person.getId(),
                person.getName(),
                person.getBio(),
                person.getCreatedAt()
        );
    }

    private String normalizeName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("name 不能为空");
        }
        String value = name.trim();
        if (value.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("name 长度不能超过 " + MAX_NAME_LENGTH);
        }
        return value;
    }

    private String normalizeBio(String bio) {
        if (bio == null) {
            return null;
        }
        String value = bio.trim();
        if (value.length() > MAX_BIO_LENGTH) {
            throw new IllegalArgumentException("bio 长度不能超过 " + MAX_BIO_LENGTH);
        }
        return value.isEmpty() ? null : value;
    }
}
