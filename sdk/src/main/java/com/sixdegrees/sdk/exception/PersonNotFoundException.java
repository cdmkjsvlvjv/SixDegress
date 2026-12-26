package com.sixdegrees.sdk.exception;

public class PersonNotFoundException extends RuntimeException {

    public PersonNotFoundException(Long id) {
        super("未找到人物，id=" + id);
    }
}
