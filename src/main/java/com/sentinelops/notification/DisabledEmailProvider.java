package com.sentinelops.notification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;
import java.util.List;

@Component
@ConditionalOnMissingBean(EmailProvider.class)
public class DisabledEmailProvider implements EmailProvider {
    @Override public boolean configured(){return false;}
    @Override public DeliveryResult send(String from,String fromName,List<String> recipients,String subject,String textBody,String htmlBody){return new DeliveryResult(false,null,"No email provider is configured");}
}
