package com.cartati.switching.clearing.messaging;

import com.cartati.switching.clearing.config.ClearingProperties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
class RabbitEventPublisher implements EventPublisher {

    private final RabbitTemplate template;
    private final ClearingProperties props;

    RabbitEventPublisher(RabbitTemplate template, ClearingProperties props) {
        this.template = template;
        this.props = props;
    }

    @Override
    public void publish(String routingKey, String messageId, byte[] body) {
        MessageProperties p = new MessageProperties();
        p.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        p.setMessageId(messageId);                                    // les consommateurs dédoublonnent sur eventId
        p.setDeliveryMode(MessageDeliveryMode.PERSISTENT);

        CorrelationData correlation = new CorrelationData(messageId);
        template.send(props.events().exchange(), routingKey, new Message(body, p), correlation);
        try {
            CorrelationData.Confirm confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirm.isAck()) {
                throw new IllegalStateException("broker refused the event");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the broker");
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("no confirmation from the broker");
        }
        if (correlation.getReturned() != null) {
            throw new IllegalStateException("event not routed to any queue (consumer queue missing?)");
        }
    }
}
