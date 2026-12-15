<?php

declare(strict_types=1);

namespace Simps\Sms;

use Closure;
use JsonException;
use Throwable;

final class Client
{
    public const BASE_URL = 'https://api.simps.io/v1';
    private const REPORT = ['ext', 'msg_id', 'mobile', 'status', 'time', 'price'];
    private const REPLY = ['content', 'mobile', 'msg_id', 'ext', 'time'];
    private const TIME = '/^(?:[0-9]{14}|[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2})$/D';

    private readonly ?Closure $gatewayAuth;

    /** @param null|callable(string, string, string): array<string, string> $gatewayAuth */
    public function __construct(
        private readonly string $spId,
        #[\SensitiveParameter] private readonly string $password,
        private readonly string $baseUrl = self::BASE_URL,
        private readonly int $timeoutMs = 10000,
        ?callable $gatewayAuth = null,
    ) {
        self::check($spId, 'spId');
        self::check($password, 'password');
        $url = parse_url($baseUrl);
        if (!isset($url['host']) || !in_array($url['scheme'] ?? '', ['http', 'https'], true)
            || isset($url['user']) || isset($url['query']) || isset($url['fragment'])) {
            throw new SmsException('validation', 'Invalid baseUrl');
        }
        if ($timeoutMs <= 0) {
            throw new SmsException('validation', 'Invalid timeoutMs');
        }
        $this->gatewayAuth = $gatewayAuth === null ? null : Closure::fromCallable($gatewayAuth);
    }

    public function sendSingle(
        string $mobile,
        string $content,
        string $ext = '',
        string $uuid = '',
        string $replyId = '',
    ): array {
        self::checkMobile($mobile);
        return $this->send('send-sms-single', $content, [
            'mobile' => $mobile, 'ext' => $ext, 'uuid' => $uuid, 'reply_id' => $replyId,
        ]);
    }

    /** @param list<string> $mobiles */
    public function sendBatch(array $mobiles, string $content, string $ext = ''): array
    {
        if (!array_is_list($mobiles) || !$mobiles || count($mobiles) > 10000) {
            throw new SmsException('validation', 'Expected 1 to 10000 mobiles');
        }
        foreach ($mobiles as $mobile) {
            self::checkMobile($mobile);
        }
        return $this->send('send-sms-batch', $content, ['mobiles' => implode(',', $mobiles), 'ext' => $ext]);
    }

    public function getReports(): array
    {
        return $this->request('report');
    }

    public function getReplies(): array
    {
        return $this->request('get-reply');
    }

    public function getBalance(): array
    {
        return $this->request('balance');
    }

    /** @return list<array{ext:string,msg_id:string,mobile:string,status:string,time:string,price:string}> */
    public static function parseReports(string $text): array
    {
        return self::parseRows($text, self::REPORT);
    }

    /** @return list<array{content:string,mobile:string,msg_id:string,ext:string,time:string,reply_id?:string}> */
    public static function parseReplies(string $text): array
    {
        return self::parseRows($text, self::REPLY);
    }

    private static function parseRows(string $text, array $fields): array
    {
        $data = trim($text, "\r\n");
        if ($data === '') {
            return [];
        }
        $records = [];
        foreach (explode('|', $data) as $index => $row) {
            $invalid = static fn () => new SmsException('protocol', 'Invalid SMS record ' . ($index + 1), body: $text);
            if (!preg_match('//u', $row)) {
                throw $invalid();
            }
            $values = explode(',', $row);
            $replyId = null;
            if ($fields === self::REPORT) {
                if (count($values) < 6 || in_array('', array_slice($values, 1, 5), true)
                    || !preg_match(self::TIME, $values[4])) {
                    throw $invalid();
                }
                $values = array_slice($values, 0, 6);
            } else {
                if (!in_array(count($values), [4, 5], true) || $values[1] === '') {
                    throw $invalid();
                }
                // Two-way callbacks append reply_id after the timestamp.
                if (count($values) === 5 && !preg_match(self::TIME, $values[4])
                    && preg_match('/^[0-9]+$/D', $values[4])) {
                    $replyId = array_pop($values);
                }
                if (count($values) === 4) {
                    array_splice($values, 2, 0, ['']);
                }
                if (!preg_match(self::TIME, $values[4]) || preg_match('/%(?![0-9a-fA-F]{2})/', $values[0])) {
                    throw $invalid();
                }
                $values[0] = urldecode($values[0]);
                if (!preg_match('//u', $values[0])) {
                    throw $invalid();
                }
            }
            $record = array_combine($fields, $values);
            if ($replyId !== null) {
                $record['reply_id'] = $replyId;
            }
            $records[] = $record;
        }
        return $records;
    }

    private static function check(mixed $value, string $name): void
    {
        if (!is_string($value) || trim($value) === '') {
            throw new SmsException('validation', "$name must be a non-empty string");
        }
    }

    private static function checkMobile(mixed $mobile): void
    {
        self::check($mobile, 'mobile');
        if (str_contains($mobile, ',')) {
            throw new SmsException('validation', 'Expected one mobile per entry');
        }
    }

    private function send(string $endpoint, string $content, array $fields): array
    {
        self::check($content, 'content');
        $params = ['content' => trim($content)];
        foreach ($fields as $key => $value) {
            if ($value !== '') {
                self::check($value, $key);
                $params[$key] = $value;
            }
        }
        return $this->request($endpoint, $params);
    }

    private function request(string $endpoint, array $fields = []): array
    {
        $method = $fields ? 'POST' : 'GET';
        $params = ['sp_id' => $this->spId] + $fields;
        ksort($params);
        $query = http_build_query($params, '', '&', PHP_QUERY_RFC3986);
        $params['signature'] = base64_encode(hash_hmac('sha1', "$method&%2F&$query", $this->password));

        $url = rtrim($this->baseUrl, '/') . '/' . $endpoint;
        $headers = ['Accept: application/json', 'Expect:'];
        $body = '';
        if ($fields) {
            $headers[] = 'Content-Type: application/json';
            try {
                $body = json_encode($params, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_THROW_ON_ERROR);
            } catch (JsonException) {
                throw new SmsException('validation', 'Invalid UTF-8 request parameters');
            }
        } else {
            $url .= '?' . http_build_query($params, '', '&', PHP_QUERY_RFC3986);
        }

        if ($this->gatewayAuth !== null) {
            $target = parse_url($url, PHP_URL_PATH) . ($fields ? '' : '?' . parse_url($url, PHP_URL_QUERY));
            try {
                $extra = ($this->gatewayAuth)($method, $target, $body);
                if (!is_array($extra)) {
                    throw new SmsException('auth', 'Invalid gateway headers');
                }
                foreach ($extra as $key => $value) {
                    if (!is_string($key) || !is_string($value) || strpbrk($key . $value, "\r\n") !== false) {
                        throw new SmsException('auth', 'Invalid gateway header');
                    }
                    $headers[] = "$key: $value";
                }
            } catch (Throwable) {
                throw new SmsException('auth', 'Gateway authentication failed');
            }
        }

        $curl = curl_init($url);
        $options = [
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_HTTP_VERSION => CURL_HTTP_VERSION_1_1,
            CURLOPT_TIMEOUT_MS => $this->timeoutMs,
            CURLOPT_HTTPHEADER => $headers,
        ];
        if ($fields) {
            $options[CURLOPT_POSTFIELDS] = $body;
        }
        curl_setopt_array($curl, $options);
        $raw = curl_exec($curl);
        if ($raw === false) {
            throw new SmsException('transport', 'SMS request failed (cURL ' . curl_errno($curl) . ')');
        }
        return self::parse($endpoint, curl_getinfo($curl, CURLINFO_RESPONSE_CODE), $raw);
    }

    private static function parse(string $endpoint, int $status, string $raw): array
    {
        $response = json_decode($raw, true, 512, JSON_BIGINT_AS_STRING);
        if (!is_array($response)) {
            $response = null;
        }
        if ($status < 200 || $status >= 300) {
            throw new SmsException('http', "HTTP $status", $status, $response, $raw);
        }
        $code = $response['code'] ?? null;
        if (!is_int($code) && !(is_string($code) && preg_match('/^(0|-?[1-9][0-9]*)$/D', $code))) {
            throw new SmsException('protocol', 'Invalid SMS response code', $status, $response, $raw);
        }
        if ($code !== 0 && $code !== '0') {
            $msg = $response['msg'] ?? null;
            throw new SmsException('business', is_string($msg) && $msg !== '' ? $msg : "SMS error $code", $status, $response, $raw);
        }

        $invalid = static fn () => new SmsException('protocol', 'Invalid SMS response data', $status, $response, $raw);
        if ($endpoint === 'send-sms-single' || $endpoint === 'send-sms-batch') {
            $id = $response['msg_id'] ?? null;
            if ((!is_string($id) && !is_int($id)) || $id === '') {
                throw $invalid();
            }
            $response['msg_id'] = (string) $id;
            if ($endpoint === 'send-sms-batch') {
                if (!is_array($response['failed_data'] ?? null)) {
                    throw $invalid();
                }
                if ($response['failed_data']) {
                    throw new SmsException('batch', 'One or more recipients failed', $status, $response, $raw);
                }
            }
        } elseif ($endpoint === 'balance') {
            $balance = $response['data']['balance'] ?? null;
            if (!is_string($balance) || $balance === '') {
                throw $invalid();
            }
        } else {
            $data = $response['data'] ?? null;
            if (!is_string($data)) {
                throw $invalid();
            }
            try {
                $response['records'] = $endpoint === 'report' ? self::parseReports($data) : self::parseReplies($data);
            } catch (SmsException $e) {
                throw new SmsException($e->kind, $e->getMessage(), $status, $response, $raw);
            }
        }
        return $response;
    }
}
