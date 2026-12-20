// Fake-gateway stands in for a payment gateway. It moves no money, and fails on purpose at
// configurable rates so that its clients have to deal with declines, errors and lost replies.
package main

import (
	"context"
	"errors"
	"fmt"
	"log"
	"math/rand/v2"
	"net/http"
	"os"
	"os/signal"
	"strconv"
	"syscall"
	"time"
)

func main() {
	rates, err := ratesFromEnv(os.Getenv)
	if err != nil {
		log.Fatal(err)
	}
	server := &http.Server{
		Addr:              ":8088",
		Handler:           NewGateway(rates, rand.Float64).Handler(),
		ReadHeaderTimeout: 5 * time.Second,
	}

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()
	go func() {
		<-ctx.Done()
		timeout, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		server.Shutdown(timeout)
	}()

	log.Printf("listening on %s with %+v", server.Addr, rates)
	if err := server.ListenAndServe(); !errors.Is(err, http.ErrServerClosed) {
		log.Fatal(err)
	}
}

// ratesFromEnv reads each rate as a number from 0 (never) to 1 (always). The default is 0.05.
func ratesFromEnv(getenv func(string) string) (Rates, error) {
	rates := Rates{}
	for name, rate := range map[string]*float64{
		"DECLINE_RATE":    &rates.Decline,
		"ERROR_RATE":      &rates.Error,
		"LOST_REPLY_RATE": &rates.LostReply,
	} {
		*rate = 0.05
		if value := getenv(name); value != "" {
			parsed, err := strconv.ParseFloat(value, 64)
			if err != nil || !(parsed >= 0 && parsed <= 1) {
				return Rates{}, fmt.Errorf("%s must be between 0 and 1, but is %q", name, value)
			}
			*rate = parsed
		}
	}
	return rates, nil
}
