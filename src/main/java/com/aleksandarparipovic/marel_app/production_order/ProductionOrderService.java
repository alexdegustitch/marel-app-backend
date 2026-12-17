package com.aleksandarparipovic.marel_app.production_order;

import com.aleksandarparipovic.marel_app.auth.CurrentUserService;
import com.aleksandarparipovic.marel_app.auth.PasswordConfirmationService;
import com.aleksandarparipovic.marel_app.common.ConflictException;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.production_order.dto.OrderCopySourceLineItemRow;
import com.aleksandarparipovic.marel_app.production_order.dto.OrderCopySourceQuantityRow;
import com.aleksandarparipovic.marel_app.production_order.dto.OrderCopySourceRow;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderCardRow;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderCreateRequest;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderDeadlineDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderDetailDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderLineItemDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderOptionDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderStatsDto;
import com.aleksandarparipovic.marel_app.production_order.dto.UserOrderRow;
import com.aleksandarparipovic.marel_app.production_order.dto.UserOrderStatsDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderUpdateRequest;
import com.aleksandarparipovic.marel_app.production_order_progress.OrderProgressService;
import com.aleksandarparipovic.marel_app.production_order_progress.dto.OrderProgressSummary;
import com.aleksandarparipovic.marel_app.production_order.repository.ProductionOrderRepository;
import com.aleksandarparipovic.marel_app.production_order.specification.ProductionOrderSpecifications;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderLineItemNoteDto;
import com.aleksandarparipovic.marel_app.production_order.dto.ProductionOrderLineItemQuantityDto;
import com.aleksandarparipovic.marel_app.production_order_deadline.ProductionOrderDeadline;
import com.aleksandarparipovic.marel_app.production_order_deadline.repository.ProductionOrderDeadlineRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item.ProductionOrderLineItem;
import com.aleksandarparipovic.marel_app.production_order_line_item.repository.ProductionOrderLineItemRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item_note.ProductionOrderLineItemNote;
import com.aleksandarparipovic.marel_app.production_order_line_item_note.repository.ProductionOrderLineItemNoteRepository;
import com.aleksandarparipovic.marel_app.production_order_line_item_quantity.ProductionOrderLineItemQuantity;
import com.aleksandarparipovic.marel_app.production_order_line_item_quantity.repository.ProductionOrderLineItemQuantityRepository;
import com.aleksandarparipovic.marel_app.order_email_view.OrderEmailState;
import com.aleksandarparipovic.marel_app.order_email_view.OrderEmailView;
import com.aleksandarparipovic.marel_app.outbox.OutboxAggregateType;
import com.aleksandarparipovic.marel_app.outbox.OutboxEventPublisher;
import com.aleksandarparipovic.marel_app.outbox.OutboxEventType;
import com.aleksandarparipovic.marel_app.search.PageableBuilder;
import com.aleksandarparipovic.marel_app.search.SearchRequest;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.config.security.AppPermission;
import com.aleksandarparipovic.marel_app.config.security.PermissionService;
import com.aleksandarparipovic.marel_app.customer.Customer;
import com.aleksandarparipovic.marel_app.customer.CustomerRepository;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerOrderLineItemNoteRow;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerOrderLineItemRow;
import com.aleksandarparipovic.marel_app.customer.dto.CustomerOrderRow;
import com.aleksandarparipovic.marel_app.production_order_recipient.ProductionOrderRecipientService;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProductionOrderService {

    private static final String DEADLINE_SORT_FIELD = "deliveryDeadline";

    /**
     * The pseudo-filter a clicked KPI sends — not a column, a derived state
     * (see {@link ProductionOrderAttention}). Stripped from the request before
     * the generic criteria builder ever sees it, exactly as {@code priorityFlags}
     * is, because it is answered in memory from the effective deadline and the
     * agreed razrada, not by a WHERE clause.
     */
    private static final String ATTENTION_FILTER_FIELD = "attention";

    /**
     * The dates a customer's order list may be sorted on, and the one it sorts
     * on when asked for anything else. A whitelist rather than a pass-through:
     * an unknown property would reach the criteria builder as a field name and
     * come back as a stack trace instead of a list.
     */
    private static final Set<String> CUSTOMER_ORDER_SORT_FIELDS = Set.of("orderDate", "creationDate");
    private static final String DEFAULT_CUSTOMER_ORDER_SORT_FIELD = "orderDate";
    private static final int MAX_CUSTOMER_ORDER_PAGE_SIZE = 200;

    /** Serbian date order, the one used everywhere else people read dates here. */
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy.");

    private final ProductionOrderRepository productionOrderRepository;
    private final ProductionOrderDeadlineRepository productionOrderDeadlineRepository;
    private final ProductionOrderLineItemRepository productionOrderLineItemRepository;
    private final ProductionOrderLineItemQuantityRepository productionOrderLineItemQuantityRepository;
    private final ProductionOrderLineItemNoteRepository productionOrderLineItemNoteRepository;
    private final ProductionOrderMapper productionOrderMapper;
    private final CurrentUserService currentUserService;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final CustomerRepository customerRepository;
    private final ProductionOrderRecipientService recipientService;
    private final PermissionService permissionService;
    private final OutboxEventPublisher outboxEventPublisher;
    private final OrderProgressService orderProgressService;
    private final PasswordConfirmationService passwordConfirmation;
    private final com.aleksandarparipovic.marel_app.product_variant.ProductVariantLineResolver productVariantLineResolver;
    private final com.aleksandarparipovic.marel_app.product_substitute.ProductSubstituteLineResolver productSubstituteLineResolver;
    private final DisplayNameService displayNameService;

    @Transactional
    public ProductionOrderDetailDto create(ProductionOrderCreateRequest req) {
        Long userId = currentUserService.getCurrentUserId();
        User user = userId != null ? userRepository.findById(userId).orElse(null) : null;

        ProductionOrder order = new ProductionOrder();
        order.setCode(req.code().trim());
        order.setName(req.name().trim());
        order.setNote(req.note());
        order.setTestingRequired(Boolean.TRUE.equals(req.testingRequired()));
        order.setCreationDate(req.creationDate());
        order.setOrderDate(req.orderDate());
        order.setDeliveryDeadline(req.deliveryDeadline());
        order.setIsHighPriority(Boolean.TRUE.equals(req.isHighPriority()));
        order.setIsAnnounced(Boolean.TRUE.equals(req.isAnnounced()));
        order.setHasSuccessiveDeliveries(Boolean.TRUE.equals(req.hasSuccessiveDeliveries()));
        order.setStatus(ProductionOrderStatus.CREATED);
        order.setIsActive(true);
        order.setUser(user);
        order.setCustomer(resolveCustomer(req.customerId()));
        order = productionOrderRepository.save(order);

        // AFTER the save, because a snapshot needs the order's id — but still
        // inside this transaction, so an order never survives with a list
        // attached and no recipients copied, nor the other way round.
        attachRequestedMailingLists(order.getId(), req.mailingListIds(), userId);

        // deadlines
        List<ProductionOrderDeadlineDto> deadlineDtos = new ArrayList<>();
        if (req.deadlines() != null) {
            for (int i = 0; i < req.deadlines().size(); i++) {
                var d = req.deadlines().get(i);
                ProductionOrderDeadline deadline = new ProductionOrderDeadline();
                deadline.setProductionOrder(order);
                deadline.setDeadlineOrder(i + 1);
                deadline.setDeadlineDateFrom(d.deadlineDateFrom());
                deadline.setDeadlineDateTo(d.deadlineDateTo());
                deadline.setQuantity(d.quantity());
                deadline.setIsActive(true);
                deadlineDtos.add(productionOrderMapper.toDeadlineDto(
                        productionOrderDeadlineRepository.save(deadline)));
            }
        }

        // line items
        List<ProductionOrderLineItemDto> lineItemDtos = new ArrayList<>();
        if (req.lineItems() != null) {
            for (var itemReq : req.lineItems()) {
                Product product = productRepository.findById(itemReq.productId())
                        .orElseThrow(() -> new EntityNotFoundException(
                                "Proizvod nije pronađen (id=" + itemReq.productId() + ")"));
                if (product.isVirtual()) {
                    throw new IllegalArgumentException(
                            "Interni proizvod „" + product.getProductName() + "“ ne može na nalog");
                }

                int totalQty = itemReq.quantities() == null ? 0 :
                        itemReq.quantities().stream()
                                .mapToInt(q -> q.quantity() != null ? q.quantity() : 0)
                                .sum();

                ProductionOrderLineItem lineItem = new ProductionOrderLineItem();
                lineItem.setProductionOrder(order);
                lineItem.setProduct(product);
                // V78: a product with live variants is ordered AS a variant.
                lineItem.setProductVariant(
                        productVariantLineResolver.resolveForLine(product, itemReq.productVariantId()));
                // V88: the exact identity ordered — NULL = the main product itself.
                lineItem.setProductSubstitute(
                        productSubstituteLineResolver.resolveForLine(product, itemReq.productSubstituteId()));
                lineItem.setQuantity(totalQty);
                lineItem.setProductDescription(itemReq.description());
                lineItem.setNote(itemReq.note());
                lineItem.setLineOrder(itemReq.lineOrder() != null ? itemReq.lineOrder() : 1);
                lineItem.setSubstitutionAllowed(Boolean.TRUE.equals(itemReq.substitutionAllowed()));
                lineItem.setIsActive(true);
                lineItem = productionOrderLineItemRepository.save(lineItem);

                List<ProductionOrderLineItemQuantityDto> quantityDtos = new ArrayList<>();
                if (itemReq.quantities() != null) {
                    for (int j = 0; j < itemReq.quantities().size(); j++) {
                        var qReq = itemReq.quantities().get(j);
                        ProductionOrderLineItemQuantity qty = new ProductionOrderLineItemQuantity();
                        qty.setProductionOrderLineItem(lineItem);
                        qty.setOrderQuantity(j + 1);
                        qty.setQuantity(qReq.quantity());
                        qty.setDeliveryDeadline(qReq.deliveryDeadline());
                        qty.setIsActive(true);
                        quantityDtos.add(productionOrderMapper.toLineItemQuantityDto(
                                productionOrderLineItemQuantityRepository.save(qty)));
                    }
                }

                lineItemDtos.add(productionOrderMapper.toLineItemDto(lineItem, quantityDtos, List.of()));
            }
        }

        // LAST, and still inside this transaction. Last because the mail this
        // event sends opens the order's conversation and should describe an order
        // that is fully written, not one still being assembled. Inside, because
        // OutboxEventPublisher is MANDATORY: an announcement must not survive a
        // rollback of the thing it announces.
        publishOrderCreated(order);

        return productionOrderMapper.toDetailDto(order, deadlineDtos, lineItemDtos);
    }

    /**
     * Opens the order's e-mail conversation.
     *
     * <p>Every later notification about this order is sent as a reply to the mail
     * this event produces, which is why it goes out even though nothing has
     * happened yet: without a first message there is nothing for the rest to hang
     * off, and each change would arrive as an unrelated mail.
     *
     * <p>Recipients come from the snapshot that {@code attachRequestedMailingLists}
     * has already written above. An order created without a mailing list has none,
     * and then no mail is queued and no conversation is opened — the first change
     * that does have recipients opens it instead.
     */
    private void publishOrderCreated(ProductionOrder order) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderCode", order.getCode());
        payload.put("orderName", order.getName());
        payload.put("actorUserId", currentUserService.getCurrentUserId());
        // The whole order, captured NOW inside the creating transaction — the
        // mail renders this, not whatever the order says when the delivery
        // worker eventually gets to it.
        payload.put("orderView", OrderEmailView.of(order.getCode(), emailState(order)));

        outboxEventPublisher.publish(
                OutboxEventType.PRODUCTION_ORDER_CREATED,
                OutboxAggregateType.PRODUCTION_ORDER,
                order.getId(),
                payload
        );
    }

    /**
     * The order as its mail displays it — the {@link OrderEmailView} input.
     *
     * <p>Separate from {@link #snapshot} although they read the same rows: the
     * snapshot exists to answer "did anything change" as compactly as possible,
     * this exists to be RENDERED, field by field, with labels a recipient reads.
     * Folding them together would couple the change gate to the mail layout.
     */
    private OrderEmailState emailState(ProductionOrder order) {
        List<OrderEmailState.Field> fields = new ArrayList<>();
        fields.add(new OrderEmailState.Field("Naziv", blankToNull(order.getName())));
        fields.add(new OrderEmailState.Field("Kupac",
                order.getCustomer() == null ? null : order.getCustomer().getName()));
        fields.add(new OrderEmailState.Field("Datum kreiranja", formatDate(order.getCreationDate())));
        fields.add(new OrderEmailState.Field("Datum porudžbine", formatDate(order.getOrderDate())));
        fields.add(new OrderEmailState.Field("Rok isporuke", blankToNull(order.getDeliveryDeadline())));
        // Flags carry "da" or nothing: four "ne" rows would bury the line that
        // matters, and a flag switched off reads as its "da" struck through.
        fields.add(new OrderEmailState.Field("Testiranje", flagValue(order.getTestingRequired())));
        fields.add(new OrderEmailState.Field("Visok prioritet", flagValue(order.getIsHighPriority())));
        fields.add(new OrderEmailState.Field("Najava", flagValue(order.getIsAnnounced())));
        fields.add(new OrderEmailState.Field("Sukcesivne isporuke",
                flagValue(order.getHasSuccessiveDeliveries())));
        fields.add(new OrderEmailState.Field("Napomena", blankToNull(order.getNote())));

        List<String> deadlines = describeDeadlines(productionOrderDeadlineRepository
                .findAllByProductionOrder_IdAndIsActiveIsTrue(order.getId()));

        List<OrderEmailState.Item> items = productionOrderLineItemRepository
                .findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(order.getId())
                .stream()
                .map(this::emailItem)
                .toList();

        return new OrderEmailState(fields, deadlines, items);
    }

    private OrderEmailState.Item emailItem(ProductionOrderLineItem item) {
        String name = item.getProduct() == null ? "-" : item.getProduct().getProductName();
        // A line ordered under a substitute identity (V88) is that identity on
        // the documents: its own name, with its code so the factory floor and
        // the customer read the same article.
        if (item.getProductSubstitute() != null) {
            var substitute = item.getProductSubstitute();
            name = substitute.getName();
            String identifier = substitute.getCode() != null ? substitute.getCode() : substitute.getCatalogNumber();
            if (identifier != null) {
                name += " (" + identifier + ")";
            }
        }
        // The ordered variant belongs in the name: without it two lines of the
        // same product in different materials read as one product ordered twice.
        String variant = variantSuffix(item.getProductVariant());
        if (variant != null) {
            name += " · " + variant;
        }
        if (item.getProductDescription() != null && !item.getProductDescription().isBlank()) {
            name += " — " + item.getProductDescription().trim();
        }

        List<ProductionOrderLineItemQuantity> quantities = productionOrderLineItemQuantityRepository
                .findByProductionOrderLineItem_IdOrderByOrderQuantityAsc(item.getId())
                .stream()
                .filter(q -> Boolean.TRUE.equals(q.getIsActive()))
                .toList();

        // "500 (do 03.09.2026.) + 50" — the partial quantities with their own
        // deadlines, or the line total when the form entered no partials.
        String quantity = quantities.isEmpty()
                ? String.valueOf(item.getQuantity())
                : quantities.stream()
                        .map(q -> q.getQuantity() + (q.getDeliveryDeadline() == null
                                ? ""
                                : " (do " + DATE_FORMAT.format(q.getDeliveryDeadline()) + ")"))
                        .collect(Collectors.joining(" + "));

        return new OrderEmailState.Item(
                emailItemKey(item.getProduct() == null ? null : item.getProduct().getId(),
                        item.getProductVariant() == null ? null : item.getProductVariant().getId(),
                        item.getProductSubstitute() == null ? null : item.getProductSubstitute().getId()),
                name,
                quantity,
                blankToNull(item.getNote()));
    }

    /**
     * What makes a line "the same line" across two saves. The product alone is
     * not enough once a product has variants: two lines differing only in
     * variant would pair with each other and a quantity would read as changed.
     * Since V88 the ordered IDENTITY counts too: the same product under another
     * code is another line. A line without either keeps the pre-V78 key, so old
     * diffs stay comparable.
     */
    private static String emailItemKey(Long productId, Long variantId, Long substituteId) {
        String key = productId == null ? "-" : String.valueOf(productId);
        if (variantId != null) {
            key += "#" + variantId;
        }
        if (substituteId != null) {
            key += "#s" + substituteId;
        }
        return key;
    }

    /**
     * How the variant is spelled in a mail: attribute by attribute when the
     * variant carries values, otherwise whatever the variant is called.
     */
    private static String variantSuffix(
            com.aleksandarparipovic.marel_app.product_variant.ProductVariant variant
    ) {
        if (variant == null) {
            return null;
        }
        String attributes = variant.attributesLabel();
        return attributes != null ? attributes : variant.displayLabel();
    }

    private static String flagValue(Boolean flag) {
        return Boolean.TRUE.equals(flag) ? "da" : null;
    }

    private static String formatDate(LocalDate date) {
        return date == null ? null : DATE_FORMAT.format(date);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * Everything about an order that a recipient would want to be told changed.
     *
     * <p>Deadlines and line items are held as ordered lists of VALUE descriptions
     * rather than rows, because update() never edits either in place — it
     * deactivates the old ones and inserts a fresh set on every save. By identity
     * every save looks like a change; by value, only a real one does.
     */
    record OrderSnapshot(
            String name,
            String note,
            String customer,
            LocalDate creationDate,
            LocalDate orderDate,
            String deliveryDeadline,
            Boolean testingRequired,
            Boolean highPriority,
            Boolean announced,
            Boolean successiveDeliveries,
            List<String> deadlines,
            List<String> lineItems
    ) {
    }

    private OrderSnapshot snapshot(ProductionOrder order) {
        return new OrderSnapshot(
                order.getName(),
                order.getNote(),
                order.getCustomer() == null ? null : order.getCustomer().getName(),
                order.getCreationDate(),
                order.getOrderDate(),
                order.getDeliveryDeadline(),
                order.getTestingRequired(),
                order.getIsHighPriority(),
                order.getIsAnnounced(),
                order.getHasSuccessiveDeliveries(),
                describeDeadlines(productionOrderDeadlineRepository
                        .findAllByProductionOrder_IdAndIsActiveIsTrue(order.getId())),
                describeLineItems(order.getId()));
    }

    /**
     * Line items as one description per line, quantities included.
     *
     * <p>Ordered by {@code lineOrder} so that reordering the same products reads
     * as a change — because it is one: the order of lines is what the shop floor
     * works through.
     */
    private List<String> describeLineItems(Long orderId) {
        return productionOrderLineItemRepository
                .findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(orderId)
                .stream()
                .map(item -> {
                    String product = item.getProduct() == null
                            ? "-" : item.getProduct().getProductName();
                    String quantities = productionOrderLineItemQuantityRepository
                            .findByProductionOrderLineItem_IdOrderByOrderQuantityAsc(item.getId())
                            .stream()
                            .filter(q -> Boolean.TRUE.equals(q.getIsActive()))
                            .map(q -> String.valueOf(q.getQuantity()))
                            .collect(Collectors.joining("+"));

                    return product + " (" + (quantities.isEmpty()
                            ? item.getQuantity() + " kom" : quantities + " kom") + ")";
                })
                .toList();
    }

    /**
     * Announces what this save actually changed — one message listing every
     * difference, not one message per field.
     *
     * <p>One save is one thing that happened, and the recipients are reading a
     * conversation. Splitting a single edit into five mails would put five
     * messages in the thread for one action and bury the one that mattered.
     *
     * <p>Nothing is published when nothing changed. update() rewrites deadlines
     * and line items on every save whether or not the form touched them, so
     * without the comparison every corrected typo would mail the whole recipient
     * list.
     */
    private void publishOrderUpdated(
            ProductionOrder order, OrderSnapshot before, OrderEmailState beforeState) {
        List<String> changes = describeChanges(before, snapshot(order));
        if (changes.isEmpty()) {
            return;
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("orderCode", order.getCode());
        payload.put("orderName", order.getName());
        payload.put("changes", changes);
        payload.put("responsibleUserId",
                order.getUser() == null ? null : order.getUser().getId());
        payload.put("actorUserId", currentUserService.getCurrentUserId());
        // The whole order with this save's differences marked — what the mail
        // strikes through and bolds. Diffed HERE, against the state captured
        // before the first setter ran, so a later save cannot smear into it.
        payload.put("orderView",
                OrderEmailView.diff(order.getCode(), beforeState, emailState(order)));

        outboxEventPublisher.publish(
                OutboxEventType.PRODUCTION_ORDER_UPDATED,
                OutboxAggregateType.PRODUCTION_ORDER,
                order.getId(),
                payload
        );
    }

    /** Each difference as a phrase a person can read without opening the app. */
    static List<String> describeChanges(OrderSnapshot before, OrderSnapshot after) {
        List<String> changes = new ArrayList<>();

        addChange(changes, "naziv", before.name(), after.name());
        addChange(changes, "kupac", before.customer(), after.customer());
        addChange(changes, "napomena", before.note(), after.note());
        addChange(changes, "datum kreiranja", before.creationDate(), after.creationDate());
        addChange(changes, "datum porudžbine", before.orderDate(), after.orderDate());
        addChange(changes, "rok isporuke", before.deliveryDeadline(), after.deliveryDeadline());
        addChange(changes, "testiranje", before.testingRequired(), after.testingRequired());
        addChange(changes, "prioritet", before.highPriority(), after.highPriority());
        addChange(changes, "najava", before.announced(), after.announced());
        addChange(changes, "sukcesivne isporuke",
                before.successiveDeliveries(), after.successiveDeliveries());
        addChange(changes, "rokovi", before.deadlines(), after.deadlines());
        addChange(changes, "stavke", before.lineItems(), after.lineItems());

        return changes;
    }

    private static void addChange(List<String> changes, String label, Object before, Object after) {
        if (Objects.equals(before, after)) {
            return;
        }
        changes.add(label + ": " + describeValue(before) + " → " + describeValue(after));
    }

    /**
     * Values as they should read in a sentence, not as {@code toString} leaves
     * them: a bare "true" or "null" in a mail to the shop floor explains nothing.
     */
    private static String describeValue(Object value) {
        if (value == null) {
            return "nije postavljeno";
        }
        if (value instanceof Boolean flag) {
            return flag ? "da" : "ne";
        }
        if (value instanceof LocalDate date) {
            return DATE_FORMAT.format(date);
        }
        if (value instanceof List<?> list) {
            return list.isEmpty() ? "nije postavljeno" : String.join(", ",
                    list.stream().map(String::valueOf).toList());
        }
        String text = String.valueOf(value);
        return text.isBlank() ? "nije postavljeno" : text;
    }

    /**
     * The deadlines as a person would read them, in display order — the form's
     * own ordering, which is what "the deadline changed" means to a recipient.
     */
    private List<String> describeDeadlines(List<ProductionOrderDeadline> deadlines) {
        return deadlines.stream()
                .sorted(Comparator.comparing(ProductionOrderDeadline::getDeadlineOrder,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(d -> {
                    String from = d.getDeadlineDateFrom() == null ? "" : DATE_FORMAT.format(d.getDeadlineDateFrom());
                    String to = d.getDeadlineDateTo() == null ? "" : DATE_FORMAT.format(d.getDeadlineDateTo());
                    String range = from.isEmpty() ? to : from + " - " + to;
                    return d.getQuantity() == null ? range : range + " (" + d.getQuantity() + " kom)";
                })
                .toList();
    }

    /**
     * Full edit of an existing order — everything except the code (immutable once
     * created) and status (changed only via markDelivered). Deadlines and line items
     * (with their quantities) are never overwritten in place: the currently active
     * ones are deactivated and a fresh set is inserted from the submitted form, same
     * as create(). This preserves the old rows for audit instead of mutating them,
     * matching the isActive soft-delete convention already used throughout this table
     * group.
     */
    @Transactional
    public ProductionOrderDetailDto update(Long id, ProductionOrderUpdateRequest req) {
        ProductionOrder order = productionOrderRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvodni nalog nije pronađen (id=" + id + ")"));
        requireNotCancelled(order);

        // BEFORE the first setter. The scalars below are mutated on the managed
        // entity in place, so a snapshot taken any later would already be the new
        // values compared against themselves — every save would report no change.
        OrderSnapshot before = snapshot(order);
        OrderEmailState beforeState = emailState(order);

        order.setName(req.name().trim());
        order.setNote(req.note());
        order.setTestingRequired(Boolean.TRUE.equals(req.testingRequired()));
        order.setCreationDate(req.creationDate());
        order.setOrderDate(req.orderDate());
        order.setDeliveryDeadline(req.deliveryDeadline());
        order.setIsHighPriority(Boolean.TRUE.equals(req.isHighPriority()));
        order.setIsAnnounced(Boolean.TRUE.equals(req.isAnnounced()));
        order.setHasSuccessiveDeliveries(Boolean.TRUE.equals(req.hasSuccessiveDeliveries()));
        // Null clears it, as with every other field on this form: the client
        // sends the whole order back on every save.
        order.setCustomer(resolveCustomer(req.customerId()));
        order = productionOrderRepository.save(order);

        for (ProductionOrderDeadline existing : productionOrderDeadlineRepository.findAllByProductionOrder_IdAndIsActiveIsTrue(id)) {
            existing.setIsActive(false);
            productionOrderDeadlineRepository.save(existing);
        }
        // The save replaces every line with a fresh row (new id), which would
        // silently strip the substitution trail off a line a substitution
        // created. Remembered here by what makes a line "the same line" across
        // two saves (product + variant, same key the mail diff uses) and put
        // back on the replacement below.
        Map<String, java.util.ArrayDeque<ProductionOrderLineItem>> substitutionTrail = new HashMap<>();
        for (ProductionOrderLineItem existing : productionOrderLineItemRepository.findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(id)) {
            if (existing.getSubstitutedFrom() != null) {
                substitutionTrail
                        .computeIfAbsent(emailItemKey(
                                existing.getProduct() == null ? null : existing.getProduct().getId(),
                                existing.getProductVariant() == null ? null : existing.getProductVariant().getId(),
                                existing.getProductSubstitute() == null ? null : existing.getProductSubstitute().getId()),
                                key -> new java.util.ArrayDeque<>())
                        .addLast(existing);
            }
            for (ProductionOrderLineItemQuantity existingQty : productionOrderLineItemQuantityRepository.findByProductionOrderLineItem_IdOrderByOrderQuantityAsc(existing.getId())) {
                if (Boolean.TRUE.equals(existingQty.getIsActive())) {
                    existingQty.setIsActive(false);
                    productionOrderLineItemQuantityRepository.save(existingQty);
                }
            }
            existing.setIsActive(false);
            productionOrderLineItemRepository.save(existing);
        }

        List<ProductionOrderDeadlineDto> deadlineDtos = new ArrayList<>();
        if (req.deadlines() != null) {
            for (int i = 0; i < req.deadlines().size(); i++) {
                var d = req.deadlines().get(i);
                ProductionOrderDeadline deadline = new ProductionOrderDeadline();
                deadline.setProductionOrder(order);
                deadline.setDeadlineOrder(i + 1);
                deadline.setDeadlineDateFrom(d.deadlineDateFrom());
                deadline.setDeadlineDateTo(d.deadlineDateTo());
                deadline.setQuantity(d.quantity());
                deadline.setIsActive(true);
                deadlineDtos.add(productionOrderMapper.toDeadlineDto(
                        productionOrderDeadlineRepository.save(deadline)));
            }
        }

        List<ProductionOrderLineItemDto> lineItemDtos = new ArrayList<>();
        if (req.lineItems() != null) {
            for (var itemReq : req.lineItems()) {
                Product product = productRepository.findById(itemReq.productId())
                        .orElseThrow(() -> new EntityNotFoundException(
                                "Proizvod nije pronađen (id=" + itemReq.productId() + ")"));
                if (product.isVirtual()) {
                    throw new IllegalArgumentException(
                            "Interni proizvod „" + product.getProductName() + "“ ne može na nalog");
                }

                int totalQty = itemReq.quantities() == null ? 0 :
                        itemReq.quantities().stream()
                                .mapToInt(q -> q.quantity() != null ? q.quantity() : 0)
                                .sum();

                ProductionOrderLineItem lineItem = new ProductionOrderLineItem();
                lineItem.setProductionOrder(order);
                lineItem.setProduct(product);
                // V78: a product with live variants is ordered AS a variant.
                lineItem.setProductVariant(
                        productVariantLineResolver.resolveForLine(product, itemReq.productVariantId()));
                // V88: the exact identity ordered — NULL = the main product itself.
                lineItem.setProductSubstitute(
                        productSubstituteLineResolver.resolveForLine(product, itemReq.productSubstituteId()));
                lineItem.setQuantity(totalQty);
                lineItem.setProductDescription(itemReq.description());
                lineItem.setNote(itemReq.note());
                lineItem.setLineOrder(itemReq.lineOrder() != null ? itemReq.lineOrder() : 1);
                lineItem.setSubstitutionAllowed(Boolean.TRUE.equals(itemReq.substitutionAllowed()));

                // The replacement of a line a substitution created keeps the
                // trail. Consumed in order, so two same-variant lines each take
                // back their own.
                java.util.ArrayDeque<ProductionOrderLineItem> replaced = substitutionTrail.get(emailItemKey(
                        itemReq.productId(),
                        lineItem.getProductVariant() == null ? null : lineItem.getProductVariant().getId(),
                        lineItem.getProductSubstitute() == null ? null : lineItem.getProductSubstitute().getId()));
                if (replaced != null && !replaced.isEmpty()) {
                    ProductionOrderLineItem predecessor = replaced.pollFirst();
                    lineItem.setSubstitutedFrom(predecessor.getSubstitutedFrom());
                    lineItem.setSubstitutedAt(predecessor.getSubstitutedAt());
                    lineItem.setSubstitutedBy(predecessor.getSubstitutedBy());
                    lineItem.setSubstitutionNote(predecessor.getSubstitutionNote());
                }

                lineItem.setIsActive(true);
                lineItem = productionOrderLineItemRepository.save(lineItem);

                List<ProductionOrderLineItemQuantityDto> quantityDtos = new ArrayList<>();
                if (itemReq.quantities() != null) {
                    for (int j = 0; j < itemReq.quantities().size(); j++) {
                        var qReq = itemReq.quantities().get(j);
                        ProductionOrderLineItemQuantity qty = new ProductionOrderLineItemQuantity();
                        qty.setProductionOrderLineItem(lineItem);
                        qty.setOrderQuantity(j + 1);
                        qty.setQuantity(qReq.quantity());
                        qty.setDeliveryDeadline(qReq.deliveryDeadline());
                        qty.setIsActive(true);
                        quantityDtos.add(productionOrderMapper.toLineItemQuantityDto(
                                productionOrderLineItemQuantityRepository.save(qty)));
                    }
                }

                lineItemDtos.add(productionOrderMapper.toLineItemDto(lineItem, quantityDtos, List.of()));
            }
        }

        publishOrderUpdated(order, before, beforeState);

        return productionOrderMapper.toDetailDto(order, deadlineDtos, lineItemDtos);
    }

    /**
     * Adds ONE line to an existing order, or grows one — the "Dodaj u ovaj
     * nalog" answer to work recorded outside the order's razrada.
     *
     * <p>Not routed through {@link #update}: that save replaces every line with
     * a fresh row, and the razrada already submitted against the old ids would
     * stop counting. This touches only what it adds; every other line, and the
     * razrada on it, stays exactly as it was.
     *
     * <p>Only on an OPEN order. A delivered order's progress is a frozen
     * snapshot, and a line slipped in afterwards would contradict it.
     */
    @Transactional
    public ProductionOrderDetailDto addLineItem(Long id, com.aleksandarparipovic.marel_app.production_order.dto.LineItemAddRequest req) {
        ProductionOrder order = productionOrderRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvodni nalog nije pronađen (id=" + id + ")"));
        requireOpen(order);

        OrderSnapshot before = snapshot(order);
        OrderEmailState beforeState = emailState(order);

        if (req.mergeIntoLineItemId() != null) {
            growLineItem(order, req);
        } else {
            createAppendedLineItem(order, req);
        }

        publishOrderUpdated(order, before, beforeState);
        return getDetail(id);
    }

    private void growLineItem(ProductionOrder order, com.aleksandarparipovic.marel_app.production_order.dto.LineItemAddRequest req) {
        ProductionOrderLineItem item = requireActiveLineOfOrder(order, req.mergeIntoLineItemId());
        // The screen offered the merge because the line matches; verified here
        // so a stale screen cannot grow the wrong line.
        boolean sameProduct = item.getProduct() != null && item.getProduct().getId().equals(req.productId());
        Long itemVariantId = item.getProductVariant() == null ? null : item.getProductVariant().getId();
        Long itemSubstituteId = item.getProductSubstitute() == null ? null : item.getProductSubstitute().getId();
        if (!sameProduct || !Objects.equals(itemVariantId, req.productVariantId())
                || !Objects.equals(itemSubstituteId, req.productSubstituteId())) {
            throw new ConflictException("Izabrana stavka ne odgovara proizvodu i varijanti koji se dodaju.");
        }

        item.setQuantity(item.getQuantity() + req.quantity());
        productionOrderLineItemRepository.save(item);

        int nextOrderQuantity = 1 + productionOrderLineItemQuantityRepository
                .findByProductionOrderLineItem_IdOrderByOrderQuantityAsc(item.getId())
                .stream()
                .mapToInt(ProductionOrderLineItemQuantity::getOrderQuantity)
                .max()
                .orElse(0);
        ProductionOrderLineItemQuantity qty = new ProductionOrderLineItemQuantity();
        qty.setProductionOrderLineItem(item);
        qty.setOrderQuantity(nextOrderQuantity);
        qty.setQuantity(req.quantity());
        qty.setDeliveryDeadline(req.deliveryDeadline());
        qty.setIsActive(true);
        productionOrderLineItemQuantityRepository.save(qty);
    }

    private void createAppendedLineItem(ProductionOrder order, com.aleksandarparipovic.marel_app.production_order.dto.LineItemAddRequest req) {
        Product product = productRepository.findById(req.productId())
                .orElseThrow(() -> new EntityNotFoundException(
                        "Proizvod nije pronađen (id=" + req.productId() + ")"));
        if (product.isVirtual()) {
            throw new IllegalArgumentException(
                    "Interni proizvod „" + product.getProductName() + "“ ne može na nalog");
        }

        int lineOrder = 1 + productionOrderLineItemRepository
                .findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(order.getId())
                .stream()
                .mapToInt(ProductionOrderLineItem::getLineOrder)
                .max()
                .orElse(0);

        ProductionOrderLineItem lineItem = new ProductionOrderLineItem();
        lineItem.setProductionOrder(order);
        lineItem.setProduct(product);
        lineItem.setProductVariant(
                productVariantLineResolver.resolveForLine(product, req.productVariantId()));
        // V88: the exact identity ordered — NULL = the main product itself.
        lineItem.setProductSubstitute(
                productSubstituteLineResolver.resolveForLine(product, req.productSubstituteId()));
        lineItem.setQuantity(req.quantity());
        lineItem.setProductDescription(req.description());
        lineItem.setNote(req.note());
        lineItem.setLineOrder(lineOrder);
        lineItem.setSubstitutionAllowed(false);
        lineItem.setIsActive(true);
        lineItem = productionOrderLineItemRepository.save(lineItem);

        ProductionOrderLineItemQuantity qty = new ProductionOrderLineItemQuantity();
        qty.setProductionOrderLineItem(lineItem);
        qty.setOrderQuantity(1);
        qty.setQuantity(req.quantity());
        qty.setDeliveryDeadline(req.deliveryDeadline());
        qty.setIsActive(true);
        productionOrderLineItemQuantityRepository.save(qty);
    }

    /**
     * "Zamenska varijanta za ostatak" — the line's customer accepts another
     * variant, the ordered one will not be finished in time, and the shortfall
     * moves to a NEW line in the chosen variant.
     *
     * <p>The original line is reduced IN PLACE to {@code keepQuantity}: its id
     * survives, so the razrada submitted against it keeps counting, now toward
     * the smaller number. The new line points back at it (who, when, why), and
     * the customer's original request stays readable on the order. Reduction
     * comes off the LATEST partial quantities first — the remainder is the part
     * that was not going to make its date.
     *
     * <p>How many of the original will really be delivered is the caller's
     * number: work logs carry no variant, so nothing can compute it better than
     * the person closing the shortfall.
     */
    @Transactional
    public ProductionOrderDetailDto substituteLineItem(
            Long id, Long lineItemId,
            com.aleksandarparipovic.marel_app.production_order.dto.LineItemSubstitutionRequest req) {
        ProductionOrder order = productionOrderRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvodni nalog nije pronađen (id=" + id + ")"));
        requireOpen(order);

        ProductionOrderLineItem original = requireActiveLineOfOrder(order, lineItemId);
        if (!Boolean.TRUE.equals(original.getSubstitutionAllowed())) {
            throw new ConflictException("Za ovu stavku nije dozvoljena zamena varijante.");
        }
        if (original.getProductVariant() == null) {
            throw new ConflictException("Stavka nema varijantu, pa nema šta da se zameni.");
        }
        if (original.getProductVariant().getId().equals(req.productVariantId())) {
            throw new ConflictException("Zamenska varijanta mora da se razlikuje od poručene.");
        }

        int total = original.getQuantity() == null ? 0 : original.getQuantity();
        if (req.keepQuantity() >= total) {
            throw new ConflictException(
                    "Na stavci je poručeno " + total + " kom — da bi zamena imala ostatak, mora da ostane manje od toga.");
        }
        int remainder = total - req.keepQuantity();

        OrderSnapshot before = snapshot(order);
        OrderEmailState beforeState = emailState(order);

        LocalDate remainderDeadline = reduceQuantitiesFromTheEnd(original, remainder);
        original.setQuantity(req.keepQuantity());
        productionOrderLineItemRepository.save(original);

        Long userId = currentUserService.getCurrentUserId();

        ProductionOrderLineItem substitute = new ProductionOrderLineItem();
        substitute.setProductionOrder(order);
        substitute.setProduct(original.getProduct());
        substitute.setProductVariant(
                productVariantLineResolver.resolveForLine(original.getProduct(), req.productVariantId()));
        // The remainder is still the same ordered identity (V88) — only the
        // variant changes hands here.
        substitute.setProductSubstitute(original.getProductSubstitute());
        substitute.setQuantity(remainder);
        substitute.setProductDescription(original.getProductDescription());
        // Right after the original, so the two read as one story on the order.
        substitute.setLineOrder(original.getLineOrder());
        // The customer's leniency is the line's property and the remainder is
        // still that line's goods — a second substitution stays possible.
        substitute.setSubstitutionAllowed(true);
        substitute.setSubstitutedFrom(original);
        substitute.setSubstitutedAt(OffsetDateTime.now());
        substitute.setSubstitutedBy(userId == null ? null : userRepository.findById(userId).orElse(null));
        substitute.setSubstitutionNote(blankToNull(req.note()));
        substitute.setIsActive(true);
        substitute = productionOrderLineItemRepository.save(substitute);

        ProductionOrderLineItemQuantity qty = new ProductionOrderLineItemQuantity();
        qty.setProductionOrderLineItem(substitute);
        qty.setOrderQuantity(1);
        qty.setQuantity(remainder);
        qty.setDeliveryDeadline(remainderDeadline);
        qty.setIsActive(true);
        productionOrderLineItemQuantityRepository.save(qty);

        publishOrderUpdated(order, before, beforeState);
        return getDetail(id);
    }

    /**
     * Takes {@code remainder} pieces off the line's partial quantities, LAST
     * first — a row fully consumed is deactivated, a row partly consumed keeps
     * the rest. Answers the deadline of the last row touched, which is the
     * date the moved remainder was due.
     */
    private LocalDate reduceQuantitiesFromTheEnd(ProductionOrderLineItem item, int remainder) {
        List<ProductionOrderLineItemQuantity> rows = productionOrderLineItemQuantityRepository
                .findByProductionOrderLineItem_IdOrderByOrderQuantityAsc(item.getId())
                .stream()
                .filter(q -> Boolean.TRUE.equals(q.getIsActive()))
                .collect(Collectors.toCollection(ArrayList::new));

        LocalDate deadline = rows.isEmpty() ? null : rows.get(rows.size() - 1).getDeliveryDeadline();

        int left = remainder;
        for (int i = rows.size() - 1; i >= 0 && left > 0; i--) {
            ProductionOrderLineItemQuantity row = rows.get(i);
            int rowQty = row.getQuantity() == null ? 0 : row.getQuantity();
            if (rowQty <= left) {
                row.setIsActive(false);
                left -= rowQty;
            } else {
                row.setQuantity(rowQty - left);
                left = 0;
            }
            productionOrderLineItemQuantityRepository.save(row);
        }
        return deadline;
    }

    /** The line, proven active and this order's — a stale id answers 404/409, not somebody else's line. */
    private ProductionOrderLineItem requireActiveLineOfOrder(ProductionOrder order, Long lineItemId) {
        ProductionOrderLineItem item = productionOrderLineItemRepository.findById(lineItemId)
                .orElseThrow(() -> new EntityNotFoundException("Stavka naloga nije pronađena (id=" + lineItemId + ")"));
        if (!item.getProductionOrder().getId().equals(order.getId())) {
            throw new EntityNotFoundException("Stavka naloga nije pronađena (id=" + lineItemId + ")");
        }
        if (!Boolean.TRUE.equals(item.getIsActive())) {
            throw new ConflictException("Stavka je u međuvremenu izmenjena — osveži nalog pa pokušaj ponovo.");
        }
        return item;
    }

    /**
     * Open means CREATED. Stricter than {@link #requireNotCancelled} on
     * purpose: a delivered order's progress is a frozen snapshot, and the
     * targeted line actions must not contradict it.
     */
    private static void requireOpen(ProductionOrder order) {
        if (order.getStatus() != ProductionOrderStatus.CREATED) {
            throw new ConflictException("Nalog je zatvoren i stavke više ne mogu da se menjaju.");
        }
    }

    /**
     * Marks an order as delivered. Simple one-way status flip — the enum only has
     * CREATED/DELIVERED, so there's no separate "status" endpoint to keep minimal.
     */
    @Transactional
    public ProductionOrderDetailDto markDelivered(Long id) {
        ProductionOrder order = productionOrderRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvodni nalog nije pronađen (id=" + id + ")"));
        requireNotCancelled(order);

        boolean alreadyDelivered = order.getStatus() == ProductionOrderStatus.DELIVERED;

        order.setStatus(ProductionOrderStatus.DELIVERED);
        if (!alreadyDelivered) {
            // SPEC odluka 16: the result is frozen WITH the status, same
            // transaction — later catalogue edits must not rewrite history.
            order.setClosedProgressSnapshot(orderProgressService.closingSnapshot(order.getId()));
            order.setDeliveredAt(OffsetDateTime.now());
        }
        order = productionOrderRepository.save(order);

        // Published only on the actual transition. Outbox idempotency is keyed on
        // the outbox row, so re-marking a delivered order would otherwise create a
        // second event and notify everybody again.
        if (!alreadyDelivered) {
            Map<String, Object> payload = new HashMap<>();
            payload.put("orderCode", order.getCode());
            payload.put("orderName", order.getName());
            payload.put("responsibleUserId",
                    order.getUser() == null ? null : order.getUser().getId());
            payload.put("actorUserId", currentUserService.getCurrentUserId());
            // The date the formal notice names, and the final order document
            // the mail carries as its PDF.
            payload.put("statusDate", DATE_FORMAT.format(LocalDate.now()));
            payload.put("orderView", OrderEmailView.of(order.getCode(), emailState(order)));

            outboxEventPublisher.publish(
                    OutboxEventType.PRODUCTION_ORDER_COMPLETED,
                    OutboxAggregateType.PRODUCTION_ORDER,
                    order.getId(),
                    payload
            );
        }

        return getDetail(order.getId());
    }

    /**
     * Calls the order off. Terminal like {@link #markDelivered}, but signed:
     * the caller re-types their password, exactly as the catalogue archives
     * ask, because this removes an order from every open list at once.
     *
     * <p>A DELIVERED order cannot be called off — it happened. Re-cancelling a
     * cancelled order is a no-op rather than an error, same as re-marking a
     * delivered one, but the signature (who, when) is written only on the
     * actual transition.
     */
    @Transactional
    public ProductionOrderDetailDto cancel(Long id, String password, Authentication authentication) {
        passwordConfirmation.confirm(authentication, password);

        ProductionOrder order = productionOrderRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvodni nalog nije pronađen (id=" + id + ")"));

        if (order.getStatus() == ProductionOrderStatus.DELIVERED) {
            throw new ConflictException("Nalog je isporučen i više ne može da se otkaže.");
        }

        if (order.getStatus() != ProductionOrderStatus.CANCELLED) {
            order.setStatus(ProductionOrderStatus.CANCELLED);
            // SPEC odluka 16: cancelled is closed too — what was worked up to
            // the call-off is the order's final, frozen figure.
            order.setClosedProgressSnapshot(orderProgressService.closingSnapshot(order.getId()));
            order.setCancelledAt(OffsetDateTime.now());
            // The identity whose password was just confirmed — the signature
            // records the signer, not whatever the session happens to hold.
            User signer = userRepository.findByUsername(authentication.getName()).orElse(null);
            order.setCancelledBy(signer);
            productionOrderRepository.save(order);

            // The conversation's formal notice that everything stops. Published
            // only on the actual transition, same as markDelivered: replaying a
            // cancel must not tell everybody twice.
            Map<String, Object> payload = new HashMap<>();
            payload.put("orderCode", order.getCode());
            payload.put("orderName", order.getName());
            payload.put("responsibleUserId",
                    order.getUser() == null ? null : order.getUser().getId());
            payload.put("actorUserId", signer == null ? null : signer.getId());
            payload.put("statusDate", DATE_FORMAT.format(LocalDate.now()));
            payload.put("orderView", OrderEmailView.of(order.getCode(), emailState(order)));

            outboxEventPublisher.publish(
                    OutboxEventType.PRODUCTION_ORDER_CANCELLED,
                    OutboxAggregateType.PRODUCTION_ORDER,
                    order.getId(),
                    payload
            );
        }

        return getDetail(order.getId());
    }

    /**
     * A cancelled order is a record, not a draft. Refused here rather than left
     * to the database, which has nothing to say about it: an order whose lines
     * could still change after it was called off would leave the record saying
     * something nobody decided.
     */
    private static void requireNotCancelled(ProductionOrder order) {
        if (order.getStatus() == ProductionOrderStatus.CANCELLED) {
            throw new ConflictException("Nalog je otkazan i više ne može da se menja.");
        }
    }

    List<ProductionOrderOptionDto> getAllActiveProductionOrders(){
        return productionOrderRepository.findByIsActiveIsTrueOrderByNameAsc()
                .stream()
                .map(productionOrderMapper::toOptionDto)
                .toList();
    }

    /**
     * The ids of the active orders that list {@code productId}, so the karton
     * order picker can float those orders to the top when a product is chosen
     * first. The membership is decided in one indexed query, server-side.
     */
    List<Long> getActiveOrderIdsForProduct(Long productId){
        return productionOrderRepository.findActiveOrderIdsByProduct(productId);
    }

    public Page<ProductionOrderCardRow> searchAll(SearchRequest request) {
        // Both pseudo-filters are lifted out BEFORE the criteria builder runs:
        // neither is a column, and a generic field named "attention" would reach
        // the builder as a JPA path and come back as a stack trace.
        ProductionOrderAttention attention = extractAndStripAttentionFilter(request);
        SearchRequest.Direction deadlineSortDirection = extractAndStripDeadlineSort(request);
        Specification<ProductionOrder> specification = ProductionOrderSpecifications.fromSearchRequest(request);

        // A derived filter, or a sort on the effective deadline, cannot be
        // expressed in SQL against these tables — both are computed from the
        // order's own deadlines AND its line items — so the whole matching set is
        // read, narrowed and ordered in memory, then paged. The measurements that
        // make that affordable are on searchAllInMemory.
        if (attention != null || deadlineSortDirection != null) {
            return searchAllInMemory(specification, request, deadlineSortDirection, attention);
        }

        Pageable pageable = stableSort(PageableBuilder.from(request));
        Page<ProductionOrder> page = productionOrderRepository.findAll(specification, pageable);
        DeadlineContext context = loadDeadlineContext(page.getContent());
        List<ProductionOrderCardRow> rows = buildCardRows(page.getContent(), context);

        return new PageImpl<>(rows, pageable, page.getTotalElements());
    }

    /**
     * What a clicked KPI narrows to — {@code null} when the request carries no
     * {@code attention} pseudo-filter. Removes it from the request so the rest of
     * the pipeline treats the request as if it were never there.
     */
    private ProductionOrderAttention extractAndStripAttentionFilter(SearchRequest request) {
        if (request == null || request.getFilters() == null) {
            return null;
        }

        ProductionOrderAttention attention = null;
        List<SearchRequest.FilterField> remaining = new ArrayList<>();
        for (SearchRequest.FilterField filter : request.getFilters()) {
            if (filter != null && ATTENTION_FILTER_FIELD.equals(filter.getField())) {
                attention = parseAttention(filter.getValue());
            } else {
                remaining.add(filter);
            }
        }

        request.setFilters(remaining);
        return attention;
    }

    private static ProductionOrderAttention parseAttention(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return ProductionOrderAttention.valueOf(value.toString().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            // An unknown value narrows to nothing rather than throwing: a stale
            // client asking for a state this server no longer has is an empty
            // list, not a 500.
            return null;
        }
    }

    /**
     * The counts the list shows above itself.
     *
     * <p>Deliberately NOT derived from the current search: the four figures are
     * "what needs attention across every open order", which is a fixed question
     * the page asks whatever the reader has filtered the rows down to. Computed
     * over all non-archived orders, once, in the same effective-deadline terms
     * the cards use so a KPI and the row it points at never disagree.
     *
     * <p>Late and due-soon read the effective deadline — the nearest of the
     * order's own deadlines and any line-item date — exactly as
     * {@link #searchAllSortedByEffectiveDeadline} does. An order with no date at
     * all counts as neither: "no rok entered" is not "late".
     *
     * <p>"Bez razrade" goes through the one source of truth for progress,
     * {@link OrderProgressService}, rather than re-deciding here what an agreed
     * scope is. Four queries whatever the number of open orders.
     */
    @Transactional(readOnly = true)
    public ProductionOrderStatsDto stats() {
        List<ProductionOrder> active = productionOrderRepository.findAll(ProductionOrderSpecifications.notArchived());

        List<ProductionOrder> open = active.stream()
                .filter(order -> order.getStatus() == ProductionOrderStatus.CREATED)
                .toList();
        // Counted, not derived from the remainder: the remainder now also holds
        // cancelled orders, which are neither open nor delivered.
        long delivered = active.stream()
                .filter(order -> order.getStatus() == ProductionOrderStatus.DELIVERED)
                .count();

        DeadlineContext context = loadDeadlineContext(open);
        LocalDate today = LocalDate.now();

        long late = 0;
        long dueSoon = 0;
        for (ProductionOrder order : open) {
            LocalDate effective = context.effectiveByOrder()
                    .getOrDefault(order.getId(), EffectiveDeadline.EMPTY).date();
            if (effective == null) {
                continue;
            }
            long days = ChronoUnit.DAYS.between(today, effective);
            if (days < 0) {
                late++;
            } else if (days <= 3) {
                dueSoon++;
            }
        }

        long withoutScope = 0;
        if (!open.isEmpty()) {
            List<Long> openIds = open.stream().map(ProductionOrder::getId).toList();
            withoutScope = orderProgressService.summaries(openIds).values().stream()
                    .filter(summary -> !summary.scopeDefined())
                    .count();
        }

        return new ProductionOrderStatsDto(active.size(), open.size(), delivered, late, dueSoon, withoutScope);
    }

    /**
     * The orders one user WROTE, for their profile — newest first, one slim row
     * each. No line items, deadlines or computed progress: the profile names the
     * order and links to it, and the order's own screen carries the rest.
     */
    @Transactional(readOnly = true)
    public Page<UserOrderRow> ordersByUser(Long userId, int page, int size) {
        return productionOrderRepository
                .findActiveByUser(userId, PageRequest.of(page, size))
                .map(order -> new UserOrderRow(
                        order.getId(),
                        order.getCode(),
                        order.getName(),
                        order.getCustomer() != null ? order.getCustomer().getId() : null,
                        order.getCustomer() != null ? order.getCustomer().getName() : null,
                        order.getOrderDate() != null ? order.getOrderDate() : order.getCreationDate(),
                        order.getStatus()));
    }

    /**
     * The three figures over that list: how many orders this user has written in
     * all, how many since the first of this month, and how many are still open.
     * Counts, not a scan — cheap however many orders the person has.
     */
    @Transactional(readOnly = true)
    public UserOrderStatsDto orderStatsByUser(Long userId) {
        long total = productionOrderRepository.countByUser_IdAndArchivedAtIsNull(userId);
        long active = productionOrderRepository.countByUser_IdAndStatusAndArchivedAtIsNull(
                userId, ProductionOrderStatus.CREATED);

        OffsetDateTime monthStart = OffsetDateTime.now()
                .with(TemporalAdjusters.firstDayOfMonth())
                .truncatedTo(ChronoUnit.DAYS);
        long thisMonth = productionOrderRepository
                .countByUser_IdAndArchivedAtIsNullAndCreatedAtGreaterThanEqual(userId, monthStart);

        return new UserOrderStatsDto(total, thisMonth, active);
    }

    /**
     * The sort a list can page through twice and get the same orders.
     *
     * <p>Two things the request cannot say for itself.
     *
     * <p><b>NULLS LAST.</b> A date nobody filled in is not the newest thing that
     * happened. PostgreSQL puts nulls first on a DESC sort, so "creation date,
     * newest first" would otherwise open on every order whose date is blank —
     * the exact orders the reader is least likely to be looking for.
     *
     * <p><b>The id last.</b> Plenty of orders share a date, and rows tied on the
     * whole sort key have no order the database is obliged to keep. It is free to
     * return them one way for page 1 and another for page 2, which shows one
     * order twice and hides another entirely. Nobody reports that as a bug; they
     * report that an order "disappeared".
     */
    private static Pageable stableSort(Pageable pageable) {
        Sort sort = pageable.getSort();
        if (sort.isUnsorted()) {
            return pageable;
        }

        List<Sort.Order> orders = new ArrayList<>();
        boolean tieBroken = false;
        for (Sort.Order order : sort) {
            orders.add(order.nullsLast());
            tieBroken |= "id".equals(order.getProperty());
        }
        if (!tieBroken) {
            orders.add(new Sort.Order(Sort.Direction.DESC, "id"));
        }

        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
    }

    /**
     * The whole matching set read, narrowed by the derived filter, ordered and
     * paged in memory. Taken whenever the answer depends on the effective
     * deadline or the agreed razrada — a sort on the deadline, a KPI's attention
     * filter, or both.
     *
     * <p>What makes reading everything affordable is the same thing the stats
     * lean on: these are bounded populations (open orders of a factory), and the
     * per-order figures come from four batch queries, never one per order.
     */
    private Page<ProductionOrderCardRow> searchAllInMemory(
            Specification<ProductionOrder> specification,
            SearchRequest request,
            SearchRequest.Direction deadlineDirection,
            ProductionOrderAttention attention
    ) {
        List<ProductionOrder> allMatching = productionOrderRepository.findAll(specification);
        DeadlineContext context = loadDeadlineContext(allMatching);

        List<ProductionOrder> narrowed = attention == null
                ? allMatching
                : filterByAttention(allMatching, attention, context);

        List<ProductionOrder> sorted = narrowed.stream()
                .sorted(inMemoryComparator(request, deadlineDirection, context))
                .toList();

        Pageable pageable = PageableBuilder.from(request);
        int fromIndex = Math.min(pageable.getPageNumber() * pageable.getPageSize(), sorted.size());
        int toIndex = Math.min(fromIndex + pageable.getPageSize(), sorted.size());
        List<ProductionOrder> pageContent = sorted.subList(fromIndex, toIndex);

        List<ProductionOrderCardRow> rows = buildCardRows(pageContent, context);
        return new PageImpl<>(rows, pageable, sorted.size());
    }

    /**
     * The open orders in one of the attention states. All three are OPEN-only
     * (a delivered order is neither late nor missing a scope), read from the same
     * effective deadline and razrada the cards and stats read.
     */
    private List<ProductionOrder> filterByAttention(
            List<ProductionOrder> orders, ProductionOrderAttention attention, DeadlineContext context) {
        List<ProductionOrder> open = orders.stream()
                .filter(order -> order.getStatus() == ProductionOrderStatus.CREATED)
                .toList();

        if (attention == ProductionOrderAttention.WITHOUT_SCOPE) {
            if (open.isEmpty()) {
                return List.of();
            }
            List<Long> openIds = open.stream().map(ProductionOrder::getId).toList();
            Set<Long> withoutScope = orderProgressService.summaries(openIds).values().stream()
                    .filter(summary -> !summary.scopeDefined())
                    .map(OrderProgressSummary::orderId)
                    .collect(Collectors.toSet());
            return open.stream().filter(order -> withoutScope.contains(order.getId())).toList();
        }

        LocalDate today = LocalDate.now();
        return open.stream().filter(order -> {
            LocalDate effective = context.effectiveByOrder()
                    .getOrDefault(order.getId(), EffectiveDeadline.EMPTY).date();
            if (effective == null) {
                return false;
            }
            long days = ChronoUnit.DAYS.between(today, effective);
            return attention == ProductionOrderAttention.LATE ? days < 0 : (days >= 0 && days <= 3);
        }).toList();
    }

    /**
     * The order for the in-memory path — the effective-deadline sort when one was
     * asked for (high-priority first, then nearest date), otherwise the request's
     * own creation-date sort, always with the id last so a page is stable.
     */
    private Comparator<ProductionOrder> inMemoryComparator(
            SearchRequest request, SearchRequest.Direction deadlineDirection, DeadlineContext context) {
        if (deadlineDirection != null) {
            Comparator<LocalDate> dateComparator = deadlineDirection == SearchRequest.Direction.DESC
                    ? Comparator.<LocalDate>reverseOrder()
                    : Comparator.<LocalDate>naturalOrder();
            return Comparator
                    .comparing((ProductionOrder order) -> !Boolean.TRUE.equals(order.getIsHighPriority()))
                    .thenComparing(
                            order -> context.effectiveByOrder().getOrDefault(order.getId(), EffectiveDeadline.EMPTY).date(),
                            Comparator.nullsLast(dateComparator))
                    .thenComparing(ProductionOrder::getId);
        }

        SearchRequest.SortField sort = firstSortField(request);
        if (sort != null && "creationDate".equals(sort.getField())) {
            Comparator<LocalDate> dateComparator = sort.getDirection() == SearchRequest.Direction.DESC
                    ? Comparator.<LocalDate>reverseOrder()
                    : Comparator.<LocalDate>naturalOrder();
            return Comparator
                    .comparing(ProductionOrder::getCreationDate, Comparator.nullsLast(dateComparator))
                    .thenComparing(ProductionOrder::getId, Comparator.reverseOrder());
        }

        return Comparator.comparing(ProductionOrder::getId, Comparator.reverseOrder());
    }

    private static SearchRequest.SortField firstSortField(SearchRequest request) {
        if (request == null || request.getSort() == null) {
            return null;
        }
        for (SearchRequest.SortField sortField : request.getSort()) {
            if (sortField != null && sortField.getField() != null) {
                return sortField;
            }
        }
        return null;
    }

    private SearchRequest.Direction extractAndStripDeadlineSort(SearchRequest request) {
        if (request == null || request.getSort() == null) {
            return null;
        }

        SearchRequest.Direction[] found = new SearchRequest.Direction[1];
        List<SearchRequest.SortField> remaining = new ArrayList<>();

        for (SearchRequest.SortField sortField : request.getSort()) {
            if (sortField != null && DEADLINE_SORT_FIELD.equals(sortField.getField())) {
                found[0] = sortField.getDirection();
            } else {
                remaining.add(sortField);
            }
        }

        request.setSort(remaining);
        return found[0];
    }

    private record EffectiveDeadline(LocalDate date, boolean fromLineItem) {
        static final EffectiveDeadline EMPTY = new EffectiveDeadline(null, false);
    }

    private record DeadlineContext(
            Map<Long, List<ProductionOrderDeadline>> deadlinesByOrder,
            Map<Long, EffectiveDeadline> effectiveByOrder
    ) {
    }

    private DeadlineContext loadDeadlineContext(List<ProductionOrder> orders) {
        List<Long> orderIds = orders.stream().map(ProductionOrder::getId).toList();

        Map<Long, List<ProductionOrderDeadline>> deadlinesByOrder = productionOrderDeadlineRepository
                .findByProductionOrder_IdInOrderByDeadlineOrderAsc(orderIds)
                .stream()
                .collect(Collectors.groupingBy(d -> d.getProductionOrder().getId()));

        List<ProductionOrderLineItem> lineItems = productionOrderLineItemRepository
                .findByProductionOrder_IdInAndIsActiveIsTrue(orderIds);
        Map<Long, List<ProductionOrderLineItem>> lineItemsByOrder = lineItems.stream()
                .collect(Collectors.groupingBy(li -> li.getProductionOrder().getId()));
        List<Long> lineItemIds = lineItems.stream().map(ProductionOrderLineItem::getId).toList();

        Map<Long, List<ProductionOrderLineItemQuantity>> quantitiesByLineItem = productionOrderLineItemQuantityRepository
                .findByProductionOrderLineItem_IdInAndIsActiveIsTrue(lineItemIds)
                .stream()
                .collect(Collectors.groupingBy(q -> q.getProductionOrderLineItem().getId()));

        Map<Long, EffectiveDeadline> effectiveByOrder = new HashMap<>();
        for (ProductionOrder order : orders) {
            LocalDate orderNearest = deadlinesByOrder.getOrDefault(order.getId(), List.of()).stream()
                    .filter(d -> Boolean.TRUE.equals(d.getIsActive()))
                    .map(ProductionOrderDeadline::getDeadlineDateTo)
                    .min(Comparator.naturalOrder())
                    .orElse(null);

            LocalDate itemNearest = lineItemsByOrder.getOrDefault(order.getId(), List.of()).stream()
                    .flatMap(li -> quantitiesByLineItem.getOrDefault(li.getId(), List.of()).stream())
                    .map(ProductionOrderLineItemQuantity::getDeliveryDeadline)
                    .filter(Objects::nonNull)
                    .min(Comparator.naturalOrder())
                    .orElse(null);

            boolean fromLineItem = itemNearest != null && (orderNearest == null || itemNearest.isBefore(orderNearest));
            LocalDate effective = fromLineItem ? itemNearest : orderNearest;
            effectiveByOrder.put(order.getId(), new EffectiveDeadline(effective, fromLineItem));
        }

        return new DeadlineContext(deadlinesByOrder, effectiveByOrder);
    }

    private List<ProductionOrderCardRow> buildCardRows(List<ProductionOrder> orders, DeadlineContext context) {
        return orders.stream()
                .map(order -> {
                    List<ProductionOrderDeadlineDto> deadlineDtos = context.deadlinesByOrder()
                            .getOrDefault(order.getId(), List.of())
                            .stream()
                            .map(productionOrderMapper::toDeadlineDto)
                            .toList();
                    EffectiveDeadline effective = context.effectiveByOrder()
                            .getOrDefault(order.getId(), EffectiveDeadline.EMPTY);
                    return productionOrderMapper.toCardRow(order, deadlineDtos, effective.date(), effective.fromLineItem());
                })
                .toList();
    }

    /**
     * The orders made for one customer, for the customer's own page.
     *
     * <p>Filtering, searching and sorting all happen HERE. The page asks for a
     * slice and renders what it is handed; it never receives the whole history
     * and narrows it in the browser, which would quietly stop being the truth
     * the moment a customer had more orders than one page.
     *
     * <p><b>The search.</b> One box over the order's code, name and note and
     * over its line items — their notes, their note lists, and the product's
     * name and code. An order is returned when ANY of those contains the text,
     * and every line item comes back marked, so the page can point at the line
     * the words are actually on rather than showing an order that looks, at a
     * glance, like it should not be there.
     *
     * @param search free text; null or blank means no search and no marks
     * @param sortBy {@code orderDate} or {@code creationDate}; anything else
     *               falls back to {@code orderDate}
     */
    @Transactional(readOnly = true)
    public Page<CustomerOrderRow> getCustomerOrders(
            Long customerId,
            String search,
            Sort.Direction direction,
            String sortBy,
            int page,
            int size
    ) {
        return getCustomerOrders(customerId, search, false, direction, sortBy, page, size);
    }

    /**
     * As above; {@code activeOnly} narrows to the orders still in CREATED —
     * the ones the customer list counts as "aktivni".
     */
    @Transactional(readOnly = true)
    public Page<CustomerOrderRow> getCustomerOrders(
            Long customerId,
            String search,
            boolean activeOnly,
            Sort.Direction direction,
            String sortBy,
            int page,
            int size
    ) {
        if (!customerRepository.existsById(customerId)) {
            throw new EntityNotFoundException("Kupac nije pronađen (id=" + customerId + ")");
        }

        String text = (search == null || search.isBlank()) ? null : search.trim();

        Specification<ProductionOrder> specification = ProductionOrderSpecifications.notArchived()
                .and(ProductionOrderSpecifications.forCustomer(customerId));
        if (activeOnly) {
            specification = specification.and(ProductionOrderSpecifications.stillRunning());
        }
        if (text != null) {
            specification = specification.and(ProductionOrderSpecifications.matchesText(text));
        }

        String sortField = CUSTOMER_ORDER_SORT_FIELDS.contains(sortBy)
                ? sortBy
                : DEFAULT_CUSTOMER_ORDER_SORT_FIELD;
        Sort.Direction sortDirection = direction == null ? Sort.Direction.DESC : direction;

        /*
         * Nulls last and the id last, for the reasons spelled out on stableSort:
         * a date nobody filled in is not the newest thing that happened, and
         * orders tied on a date must keep a fixed position or they move between
         * pages.
         */
        Pageable pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), MAX_CUSTOMER_ORDER_PAGE_SIZE),
                Sort.by(
                        new Sort.Order(sortDirection, sortField).nullsLast(),
                        new Sort.Order(Sort.Direction.DESC, "id"))
        );

        Page<ProductionOrder> orders = productionOrderRepository.findAll(specification, pageable);
        List<CustomerOrderRow> rows = buildCustomerOrderRows(orders.getContent(), text);

        return new PageImpl<>(rows, pageable, orders.getTotalElements());
    }

    /**
     * The rows for one page of a customer's orders, lines and notes included.
     *
     * <p>Two queries for the whole page rather than two per order — the lines
     * of every order on the page are fetched at once, and their notes likewise.
     */
    private List<CustomerOrderRow> buildCustomerOrderRows(List<ProductionOrder> orders, String search) {
        if (orders.isEmpty()) {
            return List.of();
        }

        List<Long> orderIds = orders.stream().map(ProductionOrder::getId).toList();
        Map<Long, List<ProductionOrderLineItem>> lineItemsByOrder = productionOrderLineItemRepository
                .findActiveWithProductByOrderIds(orderIds)
                .stream()
                .collect(Collectors.groupingBy(
                        lineItem -> lineItem.getProductionOrder().getId(),
                        LinkedHashMap::new,
                        Collectors.toList()));

        List<Long> lineItemIds = lineItemsByOrder.values().stream()
                .flatMap(List::stream)
                .map(ProductionOrderLineItem::getId)
                .toList();

        Map<Long, List<ProductionOrderLineItemNote>> notesByLineItem = lineItemIds.isEmpty()
                ? Map.of()
                : productionOrderLineItemNoteRepository.findActiveByLineItemIds(lineItemIds)
                        .stream()
                        .collect(Collectors.groupingBy(
                                lineItemNote -> lineItemNote.getProductionOrderLineItem().getId(),
                                LinkedHashMap::new,
                                Collectors.toList()));

        return orders.stream()
                .map(order -> toCustomerOrderRow(order, lineItemsByOrder, notesByLineItem, search))
                .toList();
    }

    private CustomerOrderRow toCustomerOrderRow(
            ProductionOrder order,
            Map<Long, List<ProductionOrderLineItem>> lineItemsByOrder,
            Map<Long, List<ProductionOrderLineItemNote>> notesByLineItem,
            String search
    ) {
        List<CustomerOrderLineItemRow> lineItems = lineItemsByOrder
                .getOrDefault(order.getId(), List.of())
                .stream()
                .map(lineItem -> toCustomerOrderLineItemRow(
                        lineItem, notesByLineItem.getOrDefault(lineItem.getId(), List.of()), search))
                .toList();

        return new CustomerOrderRow(
                order.getId(),
                order.getCode(),
                order.getName(),
                order.getNote(),
                order.getStatus(),
                order.getCreationDate(),
                order.getOrderDate(),
                order.getDeliveryDeadline(),
                order.getTestingRequired(),
                order.getIsHighPriority(),
                order.getIsAnnounced(),
                order.getHasSuccessiveDeliveries(),
                ProductionOrderSpecifications.containsText(order.getCode(), search)
                        || ProductionOrderSpecifications.containsText(order.getName(), search)
                        || ProductionOrderSpecifications.containsText(order.getNote(), search),
                (int) lineItems.stream().filter(CustomerOrderLineItemRow::matched).count(),
                lineItems
        );
    }

    private CustomerOrderLineItemRow toCustomerOrderLineItemRow(
            ProductionOrderLineItem lineItem,
            List<ProductionOrderLineItemNote> lineItemNotes,
            String search
    ) {
        List<CustomerOrderLineItemNoteRow> notes = lineItemNotes.stream()
                .map(lineItemNote -> new CustomerOrderLineItemNoteRow(
                        lineItemNote.getId(),
                        lineItemNote.getOrderNote(),
                        lineItemNote.getNote(),
                        ProductionOrderSpecifications.containsText(lineItemNote.getNote(), search)))
                .toList();

        Product product = lineItem.getProduct();
        // The viewer searches by the name they see — the role's own when kept.
        String productName = displayNameService.productName(product.getId(), product.getProductName());
        boolean matched = ProductionOrderSpecifications.containsText(lineItem.getNote(), search)
                || ProductionOrderSpecifications.containsText(product.getProductName(), search)
                || ProductionOrderSpecifications.containsText(productName, search)
                || ProductionOrderSpecifications.containsText(product.getProductCode(), search)
                || notes.stream().anyMatch(CustomerOrderLineItemNoteRow::matched);

        return new CustomerOrderLineItemRow(
                lineItem.getId(),
                lineItem.getLineOrder(),
                product.getId(),
                productName,
                product.getProductCode(),
                lineItem.getProductDescription(),
                variantValues(lineItem),
                lineItem.getQuantity(),
                lineItem.getNote(),
                matched,
                notes
        );
    }

    /** The line's variant as values only; null for a line without one (or a variant without values). */
    private static String variantValues(ProductionOrderLineItem lineItem) {
        var variant = lineItem.getProductVariant();
        if (variant == null) {
            return null;
        }
        String values = variant.valuesLabel();
        return values.isBlank() ? null : values;
    }

    /**
     * Past orders to copy line items OUT of.
     *
     * <p>The picker behind "Kopiraj stavku". Somebody writing an order remembers
     * having made nearly this one before, and re-typing a line — the product, the
     * description the shop floor works from, the quantities — is both slow and
     * how the description quietly drifts from the one that worked.
     *
     * <p><b>Searched, filtered, sorted and paged HERE.</b> One box over
     * everything an order is recognised by (see {@code matchesAnything}), plus
     * three narrowings that answer "which one was it" when the box cannot: who
     * wrote it, who it was for, and when it was created. The browser holds one
     * page and narrows nothing.
     *
     * <p>Every LIVE line of every matching order comes back, not only the lines
     * that matched. An order found by its customer's name has ten lines and the
     * reader may want any of them; a picker that offered only the line carrying
     * the searched word would be answering a question nobody asked. Which lines
     * DID match is marked, so they can be found among the rest.
     *
     * <p>Newest first, because the order somebody is thinking of is usually a
     * recent one.
     */
    @Transactional(readOnly = true)
    public Page<OrderCopySourceRow> searchCopySources(
            String search,
            Long customerId,
            Long userId,
            LocalDate createdFrom,
            LocalDate createdTo,
            int page,
            int size
    ) {
        String text = (search == null || search.isBlank()) ? null : search.trim();

        Specification<ProductionOrder> specification = ProductionOrderSpecifications.notArchived();
        if (text != null) {
            specification = specification.and(ProductionOrderSpecifications.matchesAnything(text));
        }
        if (customerId != null) {
            specification = specification.and(ProductionOrderSpecifications.customerIs(customerId));
        }
        if (userId != null) {
            specification = specification.and(ProductionOrderSpecifications.writtenBy(userId));
        }
        if (createdFrom != null || createdTo != null) {
            specification = specification.and(
                    ProductionOrderSpecifications.createdBetween(createdFrom, createdTo));
        }

        Pageable pageable = stableSort(PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), MAX_CUSTOMER_ORDER_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, "creationDate")));

        Page<ProductionOrder> orders = productionOrderRepository.findAll(specification, pageable);
        List<OrderCopySourceRow> rows = buildCopySourceRows(orders.getContent(), text);

        return new PageImpl<>(rows, pageable, orders.getTotalElements());
    }

    /**
     * The rows for one page of copy sources — lines, quantities and notes
     * included.
     *
     * <p>Three queries for the whole page rather than three per order. The
     * quantities matter most: they are what the copy is actually made from, so a
     * picker that fetched them lazily would fetch them for every line on screen.
     */
    private List<OrderCopySourceRow> buildCopySourceRows(List<ProductionOrder> orders, String search) {
        if (orders.isEmpty()) {
            return List.of();
        }

        List<Long> orderIds = orders.stream().map(ProductionOrder::getId).toList();
        Map<Long, List<ProductionOrderLineItem>> lineItemsByOrder = productionOrderLineItemRepository
                .findActiveWithProductByOrderIds(orderIds)
                .stream()
                .collect(Collectors.groupingBy(
                        lineItem -> lineItem.getProductionOrder().getId(),
                        LinkedHashMap::new,
                        Collectors.toList()));

        List<Long> lineItemIds = lineItemsByOrder.values().stream()
                .flatMap(List::stream)
                .map(ProductionOrderLineItem::getId)
                .toList();

        Map<Long, List<ProductionOrderLineItemQuantity>> quantitiesByLineItem = lineItemIds.isEmpty()
                ? Map.of()
                : productionOrderLineItemQuantityRepository
                        .findByProductionOrderLineItem_IdInAndIsActiveIsTrue(lineItemIds)
                        .stream()
                        .collect(Collectors.groupingBy(
                                quantity -> quantity.getProductionOrderLineItem().getId(),
                                LinkedHashMap::new,
                                Collectors.toList()));

        Map<Long, List<ProductionOrderLineItemNote>> notesByLineItem = lineItemIds.isEmpty()
                ? Map.of()
                : productionOrderLineItemNoteRepository.findActiveByLineItemIds(lineItemIds)
                        .stream()
                        .collect(Collectors.groupingBy(
                                lineItemNote -> lineItemNote.getProductionOrderLineItem().getId(),
                                LinkedHashMap::new,
                                Collectors.toList()));

        return orders.stream()
                .map(order -> toCopySourceRow(order, lineItemsByOrder, quantitiesByLineItem, notesByLineItem, search))
                .toList();
    }

    private OrderCopySourceRow toCopySourceRow(
            ProductionOrder order,
            Map<Long, List<ProductionOrderLineItem>> lineItemsByOrder,
            Map<Long, List<ProductionOrderLineItemQuantity>> quantitiesByLineItem,
            Map<Long, List<ProductionOrderLineItemNote>> notesByLineItem,
            String search
    ) {
        List<OrderCopySourceLineItemRow> lineItems = lineItemsByOrder
                .getOrDefault(order.getId(), List.of())
                .stream()
                .map(lineItem -> toCopySourceLineItemRow(
                        lineItem,
                        quantitiesByLineItem.getOrDefault(lineItem.getId(), List.of()),
                        notesByLineItem.getOrDefault(lineItem.getId(), List.of()),
                        search))
                .toList();

        Customer customer = order.getCustomer();
        User user = order.getUser();

        boolean matched = ProductionOrderSpecifications.containsText(order.getCode(), search)
                || ProductionOrderSpecifications.containsText(order.getName(), search)
                || ProductionOrderSpecifications.containsText(order.getNote(), search)
                || (customer != null && (
                        ProductionOrderSpecifications.containsText(customer.getName(), search)
                        || ProductionOrderSpecifications.containsText(customer.getCode(), search)
                        || ProductionOrderSpecifications.containsText(customer.getTaxId(), search)));

        return new OrderCopySourceRow(
                order.getId(),
                order.getCode(),
                order.getName(),
                order.getNote(),
                order.getStatus(),
                order.getCreationDate(),
                order.getOrderDate(),
                customer != null ? customer.getId() : null,
                customer != null ? customer.getName() : null,
                customer != null ? customer.getCode() : null,
                customer != null ? customer.getTaxId() : null,
                user != null ? user.getId() : null,
                user != null ? user.getFullName() : null,
                matched,
                lineItems
        );
    }

    private OrderCopySourceLineItemRow toCopySourceLineItemRow(
            ProductionOrderLineItem lineItem,
            List<ProductionOrderLineItemQuantity> quantities,
            List<ProductionOrderLineItemNote> lineItemNotes,
            String search
    ) {
        Product product = lineItem.getProduct();
        List<String> notes = lineItemNotes.stream()
                .map(ProductionOrderLineItemNote::getNote)
                .toList();

        // The quantity is matched as a NUMBER, exactly as the filter matches it —
        // see ProductionOrderSpecifications.matchesAnything for why.
        Integer number = ProductionOrderSpecifications.parseSearchNumber(search);
        boolean quantityMatched = number != null
                && (number.equals(lineItem.getQuantity())
                    || quantities.stream().anyMatch(q -> number.equals(q.getQuantity())));

        // The viewer searches by the name they see — the role's own when kept.
        String productName = displayNameService.productName(product.getId(), product.getProductName());
        boolean matched = quantityMatched
                || ProductionOrderSpecifications.containsText(lineItem.getNote(), search)
                || ProductionOrderSpecifications.containsText(lineItem.getProductDescription(), search)
                || ProductionOrderSpecifications.containsText(product.getProductName(), search)
                || ProductionOrderSpecifications.containsText(productName, search)
                || ProductionOrderSpecifications.containsText(product.getProductCode(), search)
                || notes.stream().anyMatch(note -> ProductionOrderSpecifications.containsText(note, search));

        return new OrderCopySourceLineItemRow(
                lineItem.getId(),
                lineItem.getLineOrder(),
                product.getId(),
                productName,
                product.getProductCode(),
                lineItem.getProductVariant() == null ? null : lineItem.getProductVariant().getId(),
                lineItem.getProductVariant() == null ? null : lineItem.getProductVariant().displayLabel(),
                lineItem.getProductVariant() == null ? null : lineItem.getProductVariant().attributesLabel(),
                lineItem.getProductDescription(),
                lineItem.getNote(),
                lineItem.getQuantity(),
                quantities.stream()
                        .sorted(Comparator.comparing(
                                ProductionOrderLineItemQuantity::getOrderQuantity,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                        .map(quantity -> new OrderCopySourceQuantityRow(
                                quantity.getQuantity(), quantity.getDeliveryDeadline()))
                        .toList(),
                notes,
                matched
        );
    }

    public ProductionOrderDetailDto getDetail(Long id) {
        ProductionOrder order = productionOrderRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Proizvodni nalog nije pronađen (id=" + id + ")"));

        List<ProductionOrderDeadlineDto> deadlines = productionOrderDeadlineRepository
                .findByProductionOrder_IdOrderByDeadlineOrderAsc(id)
                .stream()
                .map(productionOrderMapper::toDeadlineDto)
                .toList();

        List<ProductionOrderLineItem> activeLineItems = productionOrderLineItemRepository
                .findByProductionOrder_IdAndIsActiveIsTrueOrderByLineOrderAsc(id);

        List<ProductionOrderLineItemDto> lineItems = activeLineItems.stream()
                .map(lineItem -> {
                    List<ProductionOrderLineItemQuantityDto> quantities = productionOrderLineItemQuantityRepository
                            .findByProductionOrderLineItem_IdOrderByOrderQuantityAsc(lineItem.getId())
                            .stream()
                            .filter(q -> Boolean.TRUE.equals(q.getIsActive()))
                            .map(productionOrderMapper::toLineItemQuantityDto)
                            .toList();
                    List<ProductionOrderLineItemNoteDto> notes = productionOrderLineItemNoteRepository
                            .findByProductionOrderLineItem_IdOrderByOrderNoteAsc(lineItem.getId())
                            .stream()
                            .map(productionOrderMapper::toLineItemNoteDto)
                            .toList();
                    return productionOrderMapper.toLineItemDto(lineItem, quantities, notes);
                })
                .toList();

        return productionOrderMapper.toDetailDto(order, deadlines, lineItems);
    }

    /**
     * The customer an order says it is for.
     *
     * <p>Null in means null out — an order for nobody outside is the ordinary
     * case, not a missing value. A customer id that names nothing is a different
     * matter and is refused: silently booking the order against no customer
     * would leave somebody believing they had recorded one.
     *
     * <p>A DEACTIVATED customer is accepted here. The pickers only offer active
     * ones, but an order already booked against a customer who has since been
     * deactivated has to survive its next edit — refusing would make that order
     * unsaveable until somebody guessed why.
     */
    private Customer resolveCustomer(Long customerId) {
        if (customerId == null) return null;
        return customerRepository.findById(customerId)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Kupac nije pronađen (id=" + customerId + ")"));
    }

    /**
     * The mailing lists chosen while the order was being written.
     *
     * <p>Each one goes through the ordinary attach, so every rule that guards it
     * guards this too: read access to the list, the refusal of archived lists,
     * and the recipient de-duplication that stops one person on three lists
     * receiving three mails.
     *
     * <p><b>The permission is checked HERE and not inferred.</b> Attaching is
     * gated by PRODUCTION_ORDER_RECIPIENT_MANAGE on the recipients controller,
     * and this path does not go through that controller. Today every role that
     * may create an order also holds it, so the check never fires — which is
     * exactly why it is written down: the day somebody adds a role that may
     * create orders and nothing else, creating one must not quietly become a way
     * to mail whoever is on a list.
     */
    private void attachRequestedMailingLists(Long orderId, List<Long> mailingListIds, Long actorId) {
        if (mailingListIds == null || mailingListIds.isEmpty()) {
            return;
        }

        if (!permissionService.hasPermission(AppPermission.PRODUCTION_ORDER_RECIPIENT_MANAGE)) {
            throw new AccessDeniedException(
                    "Nemate ovlašćenje da određujete kome se nalog šalje.");
        }

        // Distinct, because the same list twice is a conflict the attach would
        // refuse — and refusing the whole order over a repeated pick in the form
        // would be punishing somebody for a double click.
        for (Long listId : mailingListIds.stream().filter(Objects::nonNull).distinct().toList()) {
            recipientService.attachMailingList(orderId, listId, actorId);
        }
    }
}
