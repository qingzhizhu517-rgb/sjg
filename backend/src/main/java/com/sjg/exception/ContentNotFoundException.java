package com.sjg.exception;

/** 只承载允许直接展示给编辑的业务提示。 */
public class ContentNotFoundException extends IllegalArgumentException {
    public ContentNotFoundException(String message) {
        super(message);
    }
}
