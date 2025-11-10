import { Theme } from '../../../state/useThemeStore';

type Palette = Record<string, string>;

/**
 * @interface ThemeDefinition
 * @description Определяет полную структуру одной темы, включая ключ, имя, цвет для превью и палитры для светлого/темного режимов.
 */
export interface ThemeDefinition {
  key: Theme;
  name: string;
  previewColor: string;
  light: Palette;
  dark: Palette;
}

// Базовая палитра (Default/Zinc)
const defaultLight: Palette = {
    '--background': '0 0% 100%', '--foreground': '222.2 84% 4.9%', '--card': '0 0% 100%',
    '--card-foreground': '222.2 84% 4.9%', '--popover': '0 0% 100%', '--popover-foreground': '222.2 84% 4.9%',
    '--primary': '222.2 47.4% 11.2%', '--primary-foreground': '210 40% 98%', '--secondary': '210 40% 96.1%',
    '--secondary-foreground': '222.2 47.4% 11.2%', '--muted': '210 40% 96.1%', '--muted-foreground': '215.4 16.3% 46.9%',
    '--accent': '210 40% 96.1%', '--accent-foreground': '222.2 47.4% 11.2%', '--destructive': '0 84.2% 60.2%',
    '--destructive-foreground': '210 40% 98%', '--border': '214.3 31.8% 91.4%', '--input': '214.3 31.8% 91.4%', '--ring': '222.2 84% 4.9%',
};
const defaultDark: Palette = {
    '--background': '222.2 84% 4.9%', '--foreground': '210 40% 98%', '--card': '222.2 84% 4.9%',
    '--card-foreground': '210 40% 98%', '--popover': '222.2 84% 4.9%', '--popover-foreground': '210 40% 98%',
    '--primary': '210 40% 98%', '--primary-foreground': '222.2 47.4% 11.2%', '--secondary': '217.2 32.6% 17.5%',
    '--secondary-foreground': '210 40% 98%', '--muted': '217.2 32.6% 17.5%', '--muted-foreground': '215 20.2% 65.1%',
    '--accent': '217.2 32.6% 17.5%', '--accent-foreground': '210 40% 98%', '--destructive': '0 62.8% 30.6%',
    '--destructive-foreground': '210 40% 98%', '--border': '217.2 32.6% 17.5%', '--input': '217.2 32.6% 17.5%', '--ring': '212.7 26.8% 83.9%',
};

/**
 * @description Централизованный каталог всех доступных тем приложения.
 * Каждая тема содержит ключ, отображаемое имя, цвет для превью и палитры.
 * Темы, кроме 'default', переопределяют только ключевые цвета, наследуя остальные.
 */
export const themes: Record<Theme, Omit<ThemeDefinition, 'key'>> = {
    default: {
        name: 'По умолчанию', previewColor: 'hsl(222.2, 47.4%, 11.2%)',
        light: defaultLight, dark: defaultDark,
    },
    sunrise: {
        name: 'Восход', previewColor: 'hsl(45, 100%, 51%)',
        light: { '--primary': '45 100% 51%', '--primary-foreground': '240 10% 3.9%', '--ring': '45 100% 51%' },
        dark: { '--primary': '45 100% 51%', '--primary-foreground': '240 10% 3.9%', '--ring': '45 100% 51%' },
    },
    emerald: {
        name: 'Изумруд', previewColor: 'hsl(142.1, 70.6%, 45.3%)',
        light: { '--primary': '142.1 76.2% 36.3%', '--primary-foreground': '0 0% 100%', '--ring': '142.1 76.2% 36.3%' },
        dark: { '--primary': '142.1 70.6% 45.3%', '--primary-foreground': '0 0% 100%', '--ring': '142.1 70.6% 45.3%' },
    },
    impulse: {
        name: 'Импульс', previewColor: 'hsl(0, 100%, 50%)',
        light: { '--primary': '0 100% 50%', '--primary-foreground': '0 0% 100%', '--ring': '0 100% 50%' },
        dark: { '--primary': '0 100% 50%', '--primary-foreground': '0 0% 100%', '--ring': '0 100% 50%' },
    },
    cobalt: {
        name: 'Кобальт', previewColor: 'hsl(206, 100%, 40%)',
        light: { '--primary': '206 100% 40%', '--primary-foreground': '0 0% 100%', '--ring': '206 100% 40%' },
        dark: { '--primary': '206 100% 50%', '--primary-foreground': '0 0% 100%', '--ring': '206 100% 50%' },
    },
};
