package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.application.port.in.CardQuery;
import com.homebanking.cards.application.port.in.CardView;
import com.homebanking.cards.application.port.in.CreateCardPaymentCommand;
import com.homebanking.cards.application.port.in.CreateCardPaymentUseCase;
import com.homebanking.cards.application.port.in.MakePurchaseCommand;
import com.homebanking.cards.application.port.in.MakePurchaseUseCase;
import com.homebanking.cards.application.port.in.RequestCardUseCase;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardNotFoundException;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.CardPaymentNotFoundException;
import com.homebanking.cards.domain.Purchase;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/**
 * Protected endpoints; the user is {@code X-User-Id}. A card, purchase, statement or payment the caller cannot see
 * answers exactly like a missing one (404).
 */
@RestController
@RequestMapping(path = "/api/cards", produces = MediaType.APPLICATION_JSON_VALUE)
class CardController {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;

    private final RequestCardUseCase requestCard;
    private final MakePurchaseUseCase makePurchase;
    private final CreateCardPaymentUseCase createPayment;
    private final CardQuery query;

    CardController(RequestCardUseCase requestCard, MakePurchaseUseCase makePurchase,
                   CreateCardPaymentUseCase createPayment, CardQuery query) {
        this.requestCard = requestCard;
        this.makePurchase = makePurchase;
        this.createPayment = createPayment;
        this.query = query;
    }

    @GetMapping("/merchants")
    MerchantsResponse merchants(@CurrentUser UUID userId) {
        return MerchantsResponse.from(query.merchants());
    }

    @PostMapping
    ResponseEntity<CardResponse> request(@CurrentUser UUID userId) {
        Card card = requestCard.requestCard(userId);
        CardView view = query.getCard(userId, card.id());
        return ResponseEntity.created(URI.create("/api/cards/" + card.id())).body(CardResponse.from(view));
    }

    @GetMapping
    CardsListResponse list(@CurrentUser UUID userId) {
        return CardsListResponse.from(query.listCards(userId));
    }

    @GetMapping("/{cardId}")
    CardResponse get(@CurrentUser UUID userId, @PathVariable String cardId) {
        return CardResponse.from(query.getCard(userId, parseCardId(cardId)));
    }

    @PostMapping(path = "/{cardId}/purchases", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<PurchaseResponse> purchase(@CurrentUser UUID userId, @PathVariable String cardId,
                                              @Valid @RequestBody PurchaseRequest request) {
        UUID id = parseCardId(cardId);
        Purchase purchase = makePurchase.purchase(new MakePurchaseCommand(userId, id, request.merchantId(),
                AmountParser.parse(request.amount()), request.installments()));
        return ResponseEntity.created(URI.create("/api/cards/" + id + "/purchases")).body(PurchaseResponse.from(purchase));
    }

    @GetMapping("/{cardId}/purchases")
    PageResponse<PurchaseListItemResponse> purchases(@CurrentUser UUID userId, @PathVariable String cardId,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        UUID id = parseCardId(cardId);
        checkPaging(page, size);
        return PageResponse.from(query.listPurchases(userId, id, page, Math.min(size, MAX_PAGE_SIZE)),
                PurchaseListItemResponse::from);
    }

    @GetMapping("/{cardId}/statements")
    PageResponse<StatementResponse> statements(@CurrentUser UUID userId, @PathVariable String cardId,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        UUID id = parseCardId(cardId);
        checkPaging(page, size);
        return PageResponse.from(query.listStatements(userId, id, page, Math.min(size, MAX_PAGE_SIZE)),
                StatementResponse::summary);
    }

    @GetMapping("/{cardId}/statements/{number}")
    StatementResponse statement(@CurrentUser UUID userId, @PathVariable String cardId,
                                @PathVariable String number) {
        UUID id = parseCardId(cardId);
        return StatementResponse.detail(query.getStatement(userId, id, parseNumber(number)));
    }

    @PostMapping(path = "/{cardId}/payments", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<PaymentAcceptedResponse> pay(@CurrentUser UUID userId, @PathVariable String cardId,
                                                @Valid @RequestBody PaymentRequest request) {
        UUID id = parseCardId(cardId);
        CardPayment payment = createPayment.create(new CreateCardPaymentCommand(userId, id,
                request.accountNumber(), AmountParser.parse(request.amount())));
        return ResponseEntity.accepted().location(URI.create("/api/cards/" + id + "/payments/" + payment.id()))
                .body(PaymentAcceptedResponse.from(payment));
    }

    @GetMapping("/{cardId}/payments/{paymentId}")
    CardPaymentResponse payment(@CurrentUser UUID userId, @PathVariable String cardId,
                                @PathVariable String paymentId) {
        UUID id = parseCardId(cardId);
        UUID parsedPayment;
        try {
            parsedPayment = UUID.fromString(paymentId);
        } catch (IllegalArgumentException e) {
            query.getCard(userId, id); // 404 CARD_NOT_FOUND first, as for a well-formed id
            throw new CardPaymentNotFoundException();
        }
        return CardPaymentResponse.from(query.getPayment(userId, id, parsedPayment));
    }

    @GetMapping("/{cardId}/payments")
    PageResponse<CardPaymentResponse> payments(@CurrentUser UUID userId, @PathVariable String cardId,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        UUID id = parseCardId(cardId);
        checkPaging(page, size);
        return PageResponse.from(query.listPayments(userId, id, page, Math.min(size, MAX_PAGE_SIZE)),
                CardPaymentResponse::from);
    }

    private static void checkPaging(int page, int size) {
        if (page < 0) {
            throw new RequestValidationException("page", "must be greater than or equal to 0");
        }
        if (size < 1) {
            throw new RequestValidationException("size", "must be greater than 0");
        }
    }

    /** A malformed id cannot be a card: same 404 as an unknown one. */
    private static UUID parseCardId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new CardNotFoundException();
        }
    }

    private static int parseNumber(String number) {
        try {
            return Integer.parseInt(number);
        } catch (NumberFormatException e) {
            return -1; // no statement has that number: the use case answers 404 STATEMENT_NOT_FOUND after the card check
        }
    }
}
