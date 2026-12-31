package com.sentinelops.notification;

import java.util.List;

/** Pluggable outbound email boundary. No provider is active until configured. */
public interface EmailProvider {
    boolean configured();
    DeliveryResult send(String from,String fromName,List<String> recipients,String subject,String textBody,String htmlBody);
    record DeliveryResult(boolean accepted,String messageId,String response) {}
}
