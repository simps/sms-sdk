package sms_test

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"reflect"
	"strings"
	"testing"

	sms "github.com/simps/sms-sdk/go"
)

func TestParseText(t *testing.T) {
	data, err := os.ReadFile("testdata/parsers.json")
	if err != nil {
		t.Fatal(err)
	}
	var cases []struct {
		Type    string
		Text    string
		Records []map[string]string
		Error   int
	}
	if err := json.Unmarshal(data, &cases); err != nil {
		t.Fatal(err)
	}
	for i, tc := range cases {
		t.Run(fmt.Sprintf("%s_%d", tc.Type, i), func(t *testing.T) {
			var got any
			var err error
			switch tc.Type {
			case "reports":
				got, err = sms.ParseReports(tc.Text)
			case "replies":
				got, err = sms.ParseReplies(tc.Text)
			default:
				t.Fatal(tc.Type)
			}
			if tc.Error != 0 {
				var failure *sms.Error
				if !errors.As(err, &failure) || failure.Kind != "protocol" || string(failure.Body) != tc.Text ||
					!strings.HasSuffix(failure.Message, fmt.Sprint(tc.Error)) || !reflect.ValueOf(got).IsNil() {
					t.Fatalf("expected protocol error at record %d, got %v %v", tc.Error, got, err)
				}
				return
			}
			if err != nil {
				t.Fatal(err)
			}
			raw, err := json.Marshal(got)
			if err != nil {
				t.Fatal(err)
			}
			var records []map[string]string
			if err := json.Unmarshal(raw, &records); err != nil {
				t.Fatal(err)
			}
			if !reflect.DeepEqual(records, tc.Records) {
				t.Fatalf("unexpected records: %s", raw)
			}
		})
	}
}
