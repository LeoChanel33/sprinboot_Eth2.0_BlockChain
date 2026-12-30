package com.example.demo.eth20.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Keep the nullable MySQL TINYINT column and boolean JSON contract in sync. */
@Converter
public class EthClientCertificationConverter implements AttributeConverter<Boolean, Byte> {
    @Override
    public Byte convertToDatabaseColumn(Boolean value) {
        return value == null ? null : (byte) (value ? 1 : 0);
    }

    @Override
    public Boolean convertToEntityAttribute(Byte value) {
        return value == null ? null : value != 0;
    }
}
