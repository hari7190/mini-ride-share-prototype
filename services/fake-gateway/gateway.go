package main

import (
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"sync"
)

// Rates are the chances of each failure, from 0 to 1.
type Rates struct {
	Decline   float64 // the charge is refused, for good
	Error     float64 // nothing happens, and the client gets a 503
	LostReply float64 // the charge is handled, but the client never hears about it
}

type chargeRequest struct {
	AmountCents int64  `json:"amountCents"`
	Currency    string `json:"currency"`
}

// Charge is a charge that was decided on, either way.
type Charge struct {
	ID             string `json:"id"`
	IdempotencyKey string `json:"idempotencyKey"`
	AmountCents    int64  `json:"amountCents"`
	Currency       string `json:"currency"`
	Status         string `json:"status"` // succeeded or declined
	Reason         string `json:"reason,omitempty"`
}

// Gateway remembers charges by idempotency key, so repeating a request never charges twice.
// They are only kept in memory: after a restart, it no longer recognises earlier keys.
type Gateway struct {
	rates  Rates
	random func() float64

	mu      sync.Mutex
	byKey   map[string]Charge
	charges []Charge
}

func NewGateway(rates Rates, random func() float64) *Gateway {
	return &Gateway{rates: rates, random: random, byKey: map[string]Charge{}, charges: []Charge{}}
}

func (g *Gateway) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /charges", g.create)
	mux.HandleFunc("GET /charges", g.list)
	mux.HandleFunc("GET /healthz", func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(http.StatusNoContent) })
	return mux
}

func (g *Gateway) create(w http.ResponseWriter, r *http.Request) {
	key := r.Header.Get("Idempotency-Key")
	var request chargeRequest
	err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 10_000)).Decode(&request)
	if key == "" || err != nil || request.AmountCents <= 0 || request.Currency == "" {
		reply(w, http.StatusBadRequest, problem("an Idempotency-Key header, amountCents above 0 and a currency are required"))
		return
	}
	if g.happens(g.rates.Error) {
		log.Printf("key=%s failing on purpose", key)
		reply(w, http.StatusServiceUnavailable, problem("temporarily unavailable"))
		return
	}

	charge, isNew := g.charge(key, request)
	if charge.AmountCents != request.AmountCents || charge.Currency != request.Currency {
		reply(w, http.StatusUnprocessableEntity, problem("this Idempotency-Key was used for a different charge"))
		return
	}
	log.Printf("key=%s %s %s %d %s new=%t", key, charge.ID, charge.Status, charge.AmountCents, charge.Currency, isNew)
	if isNew && g.happens(g.rates.LostReply) {
		log.Printf("key=%s losing the reply on purpose", key)
		panic(http.ErrAbortHandler) // closes the connection without an answer
	}
	if charge.Status == "declined" {
		reply(w, http.StatusPaymentRequired, charge)
		return
	}
	reply(w, http.StatusOK, charge)
}

// charge returns the charge already made with this key, or else makes it.
func (g *Gateway) charge(key string, request chargeRequest) (charge Charge, isNew bool) {
	g.mu.Lock()
	defer g.mu.Unlock()
	if charge, found := g.byKey[key]; found {
		return charge, false
	}
	charge = Charge{
		ID:             fmt.Sprintf("ch_%06d", len(g.charges)+1),
		IdempotencyKey: key,
		AmountCents:    request.AmountCents,
		Currency:       request.Currency,
		Status:         "succeeded",
	}
	if g.happens(g.rates.Decline) {
		charge.Status, charge.Reason = "declined", "card_declined"
	}
	g.byKey[key] = charge
	g.charges = append(g.charges, charge)
	return charge, true
}

func (g *Gateway) list(w http.ResponseWriter, _ *http.Request) {
	g.mu.Lock()
	charges := g.charges[:len(g.charges):len(g.charges)]
	g.mu.Unlock()
	reply(w, http.StatusOK, charges)
}

func (g *Gateway) happens(rate float64) bool {
	return g.random() < rate
}

func problem(message string) map[string]string {
	return map[string]string{"error": message}
}

func reply(w http.ResponseWriter, status int, body any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	json.NewEncoder(w).Encode(body)
}
