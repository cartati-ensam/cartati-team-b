package com.cartati.switching.clearing.messaging;

public interface EventPublisher {
    /** Lève une exception si le broker n'a pas confirmé ou si le message n'a été routé vers aucune file. */
    void publish(String routingKey, String messageId, byte[] body);
}
