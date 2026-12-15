<?php

declare(strict_types=1);

namespace Simps\Sms;

use RuntimeException;

final class SmsException extends RuntimeException
{
    public function __construct(
        public readonly string $kind,
        string $message,
        public readonly int $status = 0,
        public readonly ?array $response = null,
        public readonly string $body = '',
    ) {
        parent::__construct($message, (int) ($response['code'] ?? 0));
    }
}
