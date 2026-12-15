package sms

import (
	"context"
	"crypto/sha256"
	"errors"
	"fmt"
	"os"
	"strings"
	"testing"
	"time"
)

func TestValidation(t *testing.T) {
	c, err := New(Config{SpID: "001234", Password: "test-password", BaseURL: "http://127.0.0.1:1/v1"})
	if err != nil {
		t.Fatal(err)
	}
	for _, mobiles := range [][]string{nil, {"1,2"}, make([]string, 10001), {""}} {
		_, err := c.SendBatch(context.Background(), BatchRequest{Mobiles: mobiles, Content: "hello"})
		expect(t, err, "validation")
	}
}

func expect(t *testing.T, err error, kind string) *Error {
	t.Helper()
	var e *Error
	if !errors.As(err, &e) || e.Kind != kind || strings.Contains(err.Error(), "secret") {
		t.Fatalf("expected %s, got %v", kind, err)
	}
	return e
}

func TestGateway(t *testing.T) {
	baseURL := os.Getenv("SMS_TEST_URL")
	if !strings.HasPrefix(baseURL, "http://127.0.0.1:") {
		t.Skip("run via python3 tests/contract.py go")
	}
	ctx := context.Background()
	client := func(name string) *Client {
		t.Helper()
		config := Config{SpID: "001234", Password: "test-password", BaseURL: baseURL,
			GatewayAuth: func(method, target, body string) (map[string]string, error) {
				if name == "auth" {
					return nil, errors.New("secret")
				}
				digest := sha256.Sum256([]byte(method + "\n" + target + "\n" + body))
				return map[string]string{"X-Test-Case": name, "X-Test-Signature": fmt.Sprintf("%x", digest)}, nil
			},
		}
		if name == "timeout" {
			config.Timeout = 200 * time.Millisecond
		}
		c, err := New(config)
		if err != nil {
			t.Fatal(err)
		}
		return c
	}
	single := func(name string) (*SendResult, error) {
		return client(name).SendSingle(ctx, SingleRequest{Mobile: "15500000001", Content: " 验证码 123 +&/?!'()*~% ", Ext: "001", UUID: "u-1", ReplyID: "007"})
	}
	batch := func(name string) (*SendResult, error) {
		return client(name).SendBatch(ctx, BatchRequest{Mobiles: []string{"15500000001", "15500000002"}, Content: "hello", Ext: "0"})
	}
	one, err := single("single")
	if err != nil || one.MsgID != "17" {
		t.Fatalf("single: %+v %v", one, err)
	}
	many, err := batch("batch")
	if err != nil || many.MsgID != "018" {
		t.Fatalf("batch: %+v %v", many, err)
	}
	many, err = batch("batch-array")
	if err != nil || len(many.FailedData) != 0 {
		t.Fatalf("batch-array: %+v %v", many, err)
	}
	plain, err := New(Config{SpID: "001234", Password: "test-password", BaseURL: baseURL})
	if err != nil {
		t.Fatal(err)
	}
	mobiles := make([]string, 10000)
	for i := range mobiles {
		mobiles[i] = "15500000001"
	}
	many, err = plain.SendBatch(ctx, BatchRequest{Mobiles: mobiles, Content: "hello"})
	if err != nil || many.MsgID != "9007199254740993" {
		t.Fatalf("max-batch: %+v %v", many, err)
	}
	reports, err := client("reports").GetReports(ctx)
	if err != nil || reports.Hash != "abc" || !strings.HasSuffix(reports.Data, ",extra") || len(reports.Records) != 2 ||
		reports.Records[0].Price != "0.20" || reports.Records[1].Status != "FAILED" {
		t.Fatalf("reports: %+v %v", reports, err)
	}
	replies, err := client("replies").GetReplies(ctx)
	if err != nil || len(replies.Records) != 2 || replies.Records[0].Content != "退订 +,|" || replies.Records[1].MsgID != "18" {
		t.Fatalf("replies: %+v %v", replies, err)
	}
	empty, err := client("empty").GetReports(ctx)
	if err != nil || len(empty.Records) != 0 {
		t.Fatalf("empty: %+v %v", empty, err)
	}
	balance, err := client("balance").GetBalance(ctx)
	if err != nil || balance.Data.Balance != "99999.80" {
		t.Fatalf("balance: %+v %v", balance, err)
	}

	many, err = batch("partial")
	partial := expect(t, err, "batch")
	if many == nil || many.MsgID != "20" || many.FailedData["15500000002"] != "WL:CWHM" {
		t.Fatalf("partial: %+v", many)
	}
	if partial.Response["msg_id"] != "20" || partial.Response["failed_data"].(map[string]any)["15500000002"] != "WL:CWHM" {
		t.Fatal(partial.Response)
	}
	_, err = single("blocked")
	blocked := expect(t, err, "business")
	if blocked.Code != -1 || blocked.Response["data"] != "WL:NMLJ" {
		t.Fatal(blocked.Response)
	}
	_, err = single("redirect")
	if expect(t, err, "http").Status != 307 {
		t.Fatal(err)
	}
	_, err = client("http").GetBalance(ctx)
	if expect(t, err, "http").Status != 503 {
		t.Fatal(err)
	}
	for _, name := range []string{"html", "no-code"} {
		_, err = client(name).GetBalance(ctx)
		expect(t, err, "protocol")
	}
	_, err = client("bad-row").GetReplies(ctx)
	if expect(t, err, "protocol").Response["data"] != "partial,row" {
		t.Fatal(err)
	}
	_, err = client("bad-encoding").GetReplies(ctx)
	expect(t, err, "protocol")
	_, err = client("disconnect").GetReports(ctx)
	expect(t, err, "transport")
	_, err = single("timeout")
	expect(t, err, "transport")
	_, err = client("auth").GetBalance(ctx)
	expect(t, err, "auth")
}
