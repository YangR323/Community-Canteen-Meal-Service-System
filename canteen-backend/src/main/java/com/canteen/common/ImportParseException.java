package com.canteen.common;

/** 导入文件无法解析（格式错误、加密、列名不匹配等），提示用户修正后重试。 */
public class ImportParseException extends RuntimeException {
    public ImportParseException(String message) {
        super(message);
    }

    public ImportParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
