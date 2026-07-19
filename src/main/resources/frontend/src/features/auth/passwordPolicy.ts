export const PASSWORD_MIN_LENGTH = 15;
export const PASSWORD_MAX_LENGTH = 256;
// HTML maxLength counts UTF-16 code units, while the policy counts Unicode code
// points. Two code units per allowed point keeps astral characters usable.
export const PASSWORD_INPUT_MAX_LENGTH = PASSWORD_MAX_LENGTH * 2;

export const PASSWORD_POLICY_HINT =
  'Не менее 15 символов. Можно использовать длинную парольную фразу, пробелы и Unicode; обязательных комбинаций символов нет.';

export const passwordLengthError = (password: string): string | null => {
  const length = Array.from(password).length;
  if (length < PASSWORD_MIN_LENGTH) {
    return `Новый пароль должен содержать не менее ${PASSWORD_MIN_LENGTH} символов.`;
  }
  if (length > PASSWORD_MAX_LENGTH) {
    return `Новый пароль должен содержать не более ${PASSWORD_MAX_LENGTH} символов.`;
  }
  return null;
};
