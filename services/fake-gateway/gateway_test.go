package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
)

const fare = `{"amountCents":1187,"currency":"CAD"}`

// start runs a gateway on which a failure happens only if its rate is 1.
func start(t *testing.T, rates Rates) (*Gateway, string) {
	gateway := NewGateway(rates, func() float64 { return 0.5 })
	server := httptest.NewServer(gateway.Handler())
	t.Cleanup(server.Close)
	return gateway, server.URL
}

func post(url, key, body string) (int, Charge, error) {
	request, _ := http.NewRequest("POST", url+"/charges", strings.NewReader(body))
	request.Header.Set("Idempotency-Key", key)
	response, err := http.DefaultClient.Do(request)
	if err != nil {
		return 0, Charge{}, err
	}
	defer response.Body.Close()
	var charge Charge
	err = json.NewDecoder(response.Body).Decode(&charge)
	return response.StatusCode, charge, err
}

func TestRepeatedKeyChargesOnce(t *testing.T) {
	gateway, url := start(t, Rates{})
	var all sync.WaitGroup
	for range 20 {
		all.Go(func() {
			if status, charge, err := post(url, "a", fare); err != nil || status != 200 || charge.ID != "ch_000001" {
				t.Errorf("got %d %+v %v", status, charge, err)
			}
		})
	}
	all.Wait()
	if len(gateway.charges) != 1 {
		t.Errorf("%d charges, want 1", len(gateway.charges))
	}
}

func TestDeclineIsRemembered(t *testing.T) {
	gateway, url := start(t, Rates{Decline: 1})
	post(url, "a", fare)
	gateway.rates.Decline = 0
	if status, charge, _ := post(url, "a", fare); status != 402 || charge.Reason != "card_declined" {
		t.Errorf("got %d %+v", status, charge)
	}
}

func TestErrorChargesNothing(t *testing.T) {
	gateway, url := start(t, Rates{Error: 1})
	if status, _, _ := post(url, "a", fare); status != 503 || len(gateway.charges) != 0 {
		t.Errorf("got %d and %d charges", status, len(gateway.charges))
	}
}

func TestLostReplyStillChargesAndCanBeRepeated(t *testing.T) {
	gateway, url := start(t, Rates{LostReply: 1})
	if _, _, err := post(url, "a", fare); err == nil {
		t.Error("got a reply, want none")
	}
	if status, charge, err := post(url, "a", fare); status != 200 || charge.Status != "succeeded" || err != nil {
		t.Errorf("got %d %+v %v", status, charge, err)
	}
	if len(gateway.charges) != 1 {
		t.Errorf("%d charges, want 1", len(gateway.charges))
	}
}

func TestBadRequestsAreRefused(t *testing.T) {
	_, url := start(t, Rates{})
	post(url, "used", fare)
	for _, test := range []struct {
		key, body string
		want      int
	}{
		{"", fare, 400},
		{"a", "nonsense", 400},
		{"a", `{"amountCents":0,"currency":"CAD"}`, 400},
		{"used", `{"amountCents":5,"currency":"CAD"}`, 422},
	} {
		if status, _, _ := post(url, test.key, test.body); status != test.want {
			t.Errorf("key %q body %s: got %d, want %d", test.key, test.body, status, test.want)
		}
	}
}

func TestRatesFromEnv(t *testing.T) {
	env := map[string]string{"DECLINE_RATE": "0.5", "ERROR_RATE": "0"}
	rates, err := ratesFromEnv(func(name string) string { return env[name] })
	if want := (Rates{Decline: 0.5, Error: 0, LostReply: 0.05}); err != nil || rates != want {
		t.Errorf("got %+v %v, want %+v", rates, err, want)
	}
	for _, bad := range []string{"-1", "2", "NaN", "often"} {
		env["ERROR_RATE"] = bad
		if _, err := ratesFromEnv(func(name string) string { return env[name] }); err == nil {
			t.Errorf("ERROR_RATE=%s was accepted", bad)
		}
	}
}
