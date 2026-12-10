package com.trustdesk.customer;

import com.trustdesk.common.JsonConverters.StringListConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.LocalDate;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class Customer {

    @Id
    private String customerId;
    private String name;
    private String email;
    private String tier;
    private String country;
    private LocalDate createdAt;
    private boolean verified;

    @Convert(converter = StringListConverter.class)
    private List<String> tags;

    public boolean isGold() {
        return "gold".equalsIgnoreCase(tier);
    }

    public String firstName() {
        return name == null ? "there" : name.split(" ")[0];
    }
}
