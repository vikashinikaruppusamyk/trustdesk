package com.trustdesk.customer;

import com.trustdesk.common.JsonConverters.JsonNodeConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tools.jackson.databind.JsonNode;

@Entity
@Table(name = "customer_order")
@Getter
@Setter
@NoArgsConstructor
public class CustomerOrder {

    @Id
    private String orderId;
    private String customerId;
    private String status;
    private LocalDate placedAt;
    private LocalDate deliveredAt;
    private LocalDate eligibleReturnUntil;
    private BigDecimal total;
    private String currency;
    private String paymentStatus;
    private String trackingNumber;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode items;

    public List<Item> itemList() {
        List<Item> list = new ArrayList<>();
        if (items != null) {
            items.forEach(i -> list.add(new Item(
                    i.path("sku").asString(""), i.path("name").asString(""), i.path("quantity").asInt(1),
                    i.path("category").asString(""), i.path("final_sale").asBoolean(false))));
        }
        return list;
    }

    public record Item(String sku, String name, int quantity, String category, boolean finalSale) {}
}
