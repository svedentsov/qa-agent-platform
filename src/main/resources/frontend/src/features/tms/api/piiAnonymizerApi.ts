/**
 * API для анонимизации PII (Personally Identifiable Information)
 */

export type PiiType = 
  | 'EMAIL' 
  | 'PHONE_RU' 
  | 'FULL_NAME' 
  | 'ADDRESS' 
  | 'PASSPORT_RU' 
  | 'INN' 
  | 'SNILS' 
  | 'CREDIT_CARD' 
  | 'DATE_OF_BIRTH' 
  | 'IP_ADDRESS';

export type AnonymizationMethod = 'REPLACE' | 'MASK' | 'FAKE' | 'HASH' | 'REMOVE';

export interface PiiDetection {
  type: PiiType;
  fieldName?: string;
  originalValue: string;
  anonymizedValue: string;
  position?: number;
  confidence?: number;
}

export interface AnonymizationResult {
  anonymizedText?: string;
  anonymizedRecords?: Record<string, unknown>[];
  detections: PiiDetection[];
  method: AnonymizationMethod;
}

export interface PiiAnonymizerRequest {
  text?: string;
  records?: Record<string, unknown>[];
  fieldsToAnonymize?: string[];
  method?: AnonymizationMethod;
  locale?: string;
}

export interface PiiAnonymizerResponse {
  success: boolean;
  anonymizedText?: string;
  anonymizedRecords?: Record<string, unknown>[];
  detections: PiiDetection[];
  detectionsCount: number;
  method: AnonymizationMethod;
  error?: string;
}

const API_BASE = '/api/agents/pii-anonymizer';

/**
 * Анонимизировать текст
 */
export async function anonymizeText(
  text: string,
  method: AnonymizationMethod = 'REPLACE',
  locale: string = 'ru'
): Promise<PiiAnonymizerResponse> {
  const response = await fetch(API_BASE, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({
      text,
      method,
      locale
    }),
  });
  
  if (!response.ok) {
    const error = await response.json().catch(() => ({ message: response.statusText }));
    throw new Error(error.message || `Не удалось анонимизировать текст: ${response.statusText}`);
  }
  
  return response.json();
}

/**
 * Анонимизировать записи (массив объектов)
 */
export async function anonymizeRecords(
  records: Record<string, unknown>[],
  fieldsToAnonymize: string[] = [],
  method: AnonymizationMethod = 'REPLACE',
  locale: string = 'ru'
): Promise<PiiAnonymizerResponse> {
  const response = await fetch(API_BASE, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({
      records,
      fieldsToAnonymize,
      method,
      locale
    }),
  });
  
  if (!response.ok) {
    const error = await response.json().catch(() => ({ message: response.statusText }));
    throw new Error(error.message || `Не удалось анонимизировать записи: ${response.statusText}`);
  }
  
  return response.json();
}

/**
 * Получить список типов PII
 */
export const PII_TYPES_INFO: Record<PiiType, { name: string; description: string; example: string }> = {
  EMAIL: {
    name: 'Email',
    description: 'Адреса электронной почты',
    example: 'user@example.com'
  },
  PHONE_RU: {
    name: 'Телефон (РФ)',
    description: 'Российские номера телефонов',
    example: '+7 (000) 000-00-00'
  },
  FULL_NAME: {
    name: 'ФИО',
    description: 'Фамилия, имя, отчество',
    example: 'Иванов Иван Иванович'
  },
  ADDRESS: {
    name: 'Адрес',
    description: 'Почтовые адреса',
    example: 'г. Москва, ул. Ленина, д. 1'
  },
  PASSPORT_RU: {
    name: 'Паспорт (РФ)',
    description: 'Номера паспортов РФ',
    example: '12 34 567890'
  },
  INN: {
    name: 'ИНН',
    description: 'Идентификационный номер налогоплательщика',
    example: '1234567890'
  },
  SNILS: {
    name: 'СНИЛС',
    description: 'Страховой номер индивидуального лицевого счёта',
    example: '123-456-789 00'
  },
  CREDIT_CARD: {
    name: 'Банковская карта',
    description: 'Номера банковских карт',
    example: '1234 5678 9012 3456'
  },
  DATE_OF_BIRTH: {
    name: 'Дата рождения',
    description: 'Даты рождения',
    example: '01.01.1990'
  },
  IP_ADDRESS: {
    name: 'IP-адрес',
    description: 'IP-адреса',
    example: '192.168.1.1'
  }
};

/**
 * Получить список методов анонимизации
 */
export const ANONYMIZATION_METHODS: Record<AnonymizationMethod, { name: string; description: string }> = {
  REPLACE: {
    name: 'Замена',
    description: 'Замена на плейсхолдер [EMAIL], [PHONE_RU] и т.д.'
  },
  MASK: {
    name: 'Маскирование',
    description: 'Частичное маскирование (j***@gmail.com)'
  },
  FAKE: {
    name: 'Фейковые данные',
    description: 'Замена на реалистичное фейковое значение'
  },
  HASH: {
    name: 'Хеш',
    description: 'Замена на хеш-значение'
  },
  REMOVE: {
    name: 'Удаление',
    description: 'Полное удаление PII'
  }
};
