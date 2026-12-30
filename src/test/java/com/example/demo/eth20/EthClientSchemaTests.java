package com.example.demo.eth20;

import com.example.demo.eth20.entity.EthClient;
import com.example.demo.eth20.entity.EthClientCertificationConverter;
import com.example.demo.eth20.repository.EthClientRepository;
import com.example.demo.eth20.service.jpa.EthClientService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EthClientSchemaTests {
    @Test void certificationMapsNullableTinyintToBoolean() {
        var converter = new EthClientCertificationConverter();
        assertNull(converter.convertToDatabaseColumn(null));
        assertNull(converter.convertToEntityAttribute(null));
        assertEquals(Byte.valueOf((byte) 0), converter.convertToDatabaseColumn(false));
        assertEquals(Byte.valueOf((byte) 1), converter.convertToDatabaseColumn(true));
        assertEquals(Boolean.FALSE, converter.convertToEntityAttribute((byte) 0));
        assertEquals(Boolean.TRUE, converter.convertToEntityAttribute((byte) 1));
    }

    @Test void newClientCannotChooseAnAlreadyCertifiedState() {
        var repository = mock(EthClientRepository.class);
        when(repository.saveAndFlush(any(EthClient.class))).thenAnswer(call -> call.getArgument(0));
        var service = new EthClientService(new com.example.demo.common.response.ResponseCodes(), repository);
        var client = new EthClient();
        client.setAccount("test-client");
        client.setPassword("test-password");
        client.setCertification(true);
        client.setHashKey("forged-client-key");
        assertEquals(Boolean.FALSE, service.create(client).getCertification());
        assertTrue(client.getHashKey().matches("[0-9a-f]{64}"));
        assertNotEquals("forged-client-key", client.getHashKey());
    }

    @Test void omittedCertificationPreservesExistingValueIncludingNull() {
        var repository = mock(EthClientRepository.class);
        when(repository.saveAndFlush(any(EthClient.class))).thenAnswer(call -> call.getArgument(0));
        var service = new EthClientService(new com.example.demo.common.response.ResponseCodes(), repository);
        for (Boolean certification : new Boolean[] { null, false, true }) {
            var existing = new EthClient();
            existing.setId(7);
            existing.setPassword("existing-hash");
            existing.setHashKey("existing-client-key");
            existing.setCertification(certification);
            when(repository.findById(7)).thenReturn(Optional.of(existing));
            var update = new EthClient();
            update.setAccount("test-client");
            var saved = service.update(7, update);
            assertEquals(certification, saved.getCertification());
            assertEquals("existing-hash", saved.getPassword());
            assertEquals("existing-client-key", saved.getHashKey());
        }
    }
}
