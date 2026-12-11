package com.trustdesk.knowledge;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class KbDocument {

    @Id
    private String docId;
    private String title;
    private String content;
    private String sourcePath;
    private String version;
    private String audience;
    private String checksum;
    /** False when ingestion found instructions aimed at the AI. Untrusted docs never reach a prompt. */
    private boolean trusted;
    private String quarantineReason;
    private OffsetDateTime ingestedAt;
}
