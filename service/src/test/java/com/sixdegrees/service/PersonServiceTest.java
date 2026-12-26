package com.sixdegrees.service;

import com.sixdegrees.mapper.PersonMapper;
import com.sixdegrees.repository.entity.Person;
import com.sixdegrees.sdk.dto.PersonDto;
import com.sixdegrees.sdk.exception.PersonNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PersonServiceTest {

    @Mock
    private PersonMapper personMapper;

    @InjectMocks
    private PersonServiceImpl personService;

    @Test
    void createNormalizesInputAndReturnsDto() {
        when(personMapper.insert(any(Person.class))).thenAnswer(invocation -> {
            Person person = invocation.getArgument(0);
            person.setId(7L);
            return 1;
        });

        PersonDto result = personService.create("  Alice  ", "  hello  ");

        assertThat(result.getId()).isEqualTo(7L);
        assertThat(result.getName()).isEqualTo("Alice");
        assertThat(result.getBio()).isEqualTo("hello");
        assertThat(result.getCreatedAt()).isNotNull();

        ArgumentCaptor<Person> captor = ArgumentCaptor.forClass(Person.class);
        verify(personMapper).insert(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("Alice");
        assertThat(captor.getValue().getBio()).isEqualTo("hello");
    }

    @Test
    void createRejectsBlankName() {
        assertThatThrownBy(() -> personService.create("   ", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");

        verifyNoInteractions(personMapper);
    }

    @Test
    void getThrowsWhenPersonDoesNotExist() {
        when(personMapper.selectById(42L)).thenReturn(null);

        assertThatThrownBy(() -> personService.get(42L))
                .isInstanceOf(PersonNotFoundException.class)
                .hasMessageContaining("42");
    }

    @Test
    void deleteThrowsWhenPersonDoesNotExist() {
        when(personMapper.deleteById(42L)).thenReturn(0);

        assertThatThrownBy(() -> personService.delete(42L))
                .isInstanceOf(PersonNotFoundException.class);

        verify(personMapper).deleteById(42L);
    }
}
