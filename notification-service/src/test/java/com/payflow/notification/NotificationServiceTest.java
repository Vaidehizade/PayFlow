package com.payflow.notification;

import com.payflow.notification.consumer.ProcessedEventRepository;
import com.payflow.notification.domain.NotificationRepository;
import com.payflow.notification.domain.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class NotificationServiceTest {

    @Test
    void sendsAndRecordsANewNotification() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        ProcessedEventRepository processedEventRepository = mock(ProcessedEventRepository.class);
        ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
        when(processedEventRepository.existsById("evt-1")).thenReturn(false);
        NotificationService service = new NotificationService(notificationRepository, processedEventRepository, eventPublisher);

        boolean sent = service.send("evt-1", "PaymentSucceeded", "cust-1", "EMAIL", "hello");

        assertThat(sent).isTrue();
        verify(notificationRepository, times(1)).save(any());
        verify(processedEventRepository, times(1)).save(any());
        verify(eventPublisher, times(1)).publishEvent(any());
    }

    @Test
    void redeliveredEventIsNotSentTwice() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        ProcessedEventRepository processedEventRepository = mock(ProcessedEventRepository.class);
        ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
        when(processedEventRepository.existsById("evt-1")).thenReturn(true);
        NotificationService service = new NotificationService(notificationRepository, processedEventRepository, eventPublisher);

        boolean sent = service.send("evt-1", "PaymentSucceeded", "cust-1", "EMAIL", "hello");

        assertThat(sent).isFalse();
        verifyNoInteractions(notificationRepository);
        verifyNoInteractions(eventPublisher);
    }
}
