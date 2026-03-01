# Table Components - Atomic Design

Переиспользуемые компоненты таблицы, построенные по принципу атомарного дизайна.

## Структура

```
components/table/
├── atoms/                    # Атомы - базовые элементы
│   ├── TableCheckbox.tsx     # Чекбокс для таблицы
│   ├── TableSortIcon.tsx     # Иконка сортировки
│   ├── TableCell.tsx         # Ячейка таблицы
│   ├── TableHeaderCell.tsx   # Ячейка заголовка
│   ├── PaginationButton.tsx  # Кнопка пагинации
│   ├── PaginationInfo.tsx    # Информация о записях ("1-40 из 140")
│   ├── PaginationEllipsis.tsx # Многоточие в пагинации
│   └── PageSizeSelect.tsx    # Выбор размера страницы
├── molecules/                # Молекулы - комбинации атомов
│   ├── TableHeader.tsx       # Заголовок таблицы
│   ├── TableRow.tsx          # Строка таблицы
│   ├── TablePagination.tsx   # Пагинация
│   ├── TableColumnSettings.tsx # Настройки колонок
│   └── ActionsMenu.tsx       # Меню действий
├── organisms/                # Организмы - полноценные компоненты
│   └── DataTable.tsx         # Полноценная таблица
├── hooks/
│   └── useTableSettings.ts   # Хуки для управления состоянием
├── styles/
│   └── Table.module.css      # Общие стили
├── types.ts                  # TypeScript типы
└── index.ts                  # Экспорты
```

## Использование

### Базовое использование DataTable

```tsx
import { DataTable, ColumnDef, useTableSettings, useTableSelection } from '@/components/table';

interface User {
  id: string;
  name: string;
  email: string;
  role: string;
}

const DEFAULT_COLUMNS: ColumnDef<User>[] = [
  { key: 'checkbox', label: '', width: '44px', sortable: false, visible: true, order: 0 },
  { key: 'name', label: 'Имя', width: '1fr', sortable: true, visible: true, order: 1 },
  { key: 'email', label: 'Email', width: '1fr', sortable: true, visible: true, order: 2 },
  { key: 'role', label: 'Роль', width: '100px', sortable: true, visible: true, order: 3, align: 'right' },
  { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 4, align: 'center' },
];

const UsersTable: React.FC<{ users: User[] }> = ({ users }) => {
  const { columns, pageSize, setPageSize, toggleColumnVisibility, moveColumn, resetSettings } = 
    useTableSettings<User>('users-table', DEFAULT_COLUMNS);
  
  const { selectedIds, isAllSelected, isIndeterminate, selectAll, selectRow } = 
    useTableSelection(users.map(u => u.id));

  const columnsWithRenderers = columns.map(col => ({
    ...col,
    render: (user: User) => {
      switch (col.key) {
        case 'name':
          return <span>{user.name}</span>;
        case 'email':
          return <a href={`mailto:${user.email}`}>{user.email}</a>;
        case 'role':
          return <Badge>{user.role}</Badge>;
        default:
          return null;
      }
    },
  }));

  return (
    <DataTable<User>
      data={users}
      columns={columnsWithRenderers}
      getItemId={(user) => user.id}
      selectedIds={selectedIds}
      onSelectRow={selectRow}
      onSelectAll={selectAll}
      isAllSelected={isAllSelected}
      isIndeterminate={isIndeterminate}
      pageSize={pageSize}
      onPageSizeChange={setPageSize}
      columnSettings={{
        allColumns: columns,
        onToggleVisibility: toggleColumnVisibility,
        onMoveColumn: moveColumn,
        onReset: resetSettings,
      }}
      emptyMessage="Пользователи не найдены"
    />
  );
};
```

### Использование отдельных компонентов

#### Atoms

```tsx
import { TableCheckbox, TableSortIcon, TableCell, TableHeaderCell } from '@/components/table';

// Чекбокс
<TableCheckbox 
  checked={isSelected} 
  indeterminate={isIndeterminate} 
  onChange={handleChange} 
/>

// Иконка сортировки
<TableSortIcon sorted={isSorted} desc={isDesc} />

// Ячейка
<TableCell width="100px" align="right">
  {content}
</TableCell>

// Ячейка заголовка
<TableHeaderCell 
  sortable 
  sorted={isSorted} 
  desc={isDesc} 
  onSort={() => handleSort('field')}
>
  Название
</TableHeaderCell>
```

#### Molecules

```tsx
import { TableHeader, TableRow, TablePagination, TableColumnSettings, ActionsMenu } from '@/components/table';

// Заголовок таблицы
<TableHeader
  columns={columns}
  gridTemplateColumns="44px 1fr 1fr 100px 50px"
  isAllSelected={isAllSelected}
  isIndeterminate={isIndeterminate}
  onSelectAll={selectAll}
  onSort={handleSort}
  sortState={{ field: 'name', desc: true }}
/>

// Пагинация
<TablePagination
  currentPage={1}
  totalPages={10}
  pageSize={25}
  totalItems={250}
  pageSizeOptions={[10, 25, 50, 100]}
  onPageChange={handlePageChange}
  onPageSizeChange={handlePageSizeChange}
/>

// Меню действий
<ActionsMenu
  isOpen={isOpen}
  position={{ top: 100, left: 200 }}
  items={[
    { label: 'Редактировать', onClick: handleEdit },
    { label: 'Удалить', onClick: handleDelete, danger: true },
  ]}
  onClose={() => setIsOpen(false)}
/>
```

## API

### DataTable Props

| Prop | Type | Required | Description |
|------|------|----------|-------------|
| `data` | `T[]` | ✅ | Массив данных для отображения |
| `columns` | `ColumnDef<T>[]` | ✅ | Определения колонок |
| `getItemId` | `(item: T) => string` | ✅ | Функция получения ID элемента |
| `onEdit` | `(item: T) => void` | | Обработчик редактирования |
| `onDelete` | `(item: T) => void` | | Обработчик удаления |
| `selectedIds` | `Set<string>` | | Выбранные ID |
| `onSelectRow` | `(id: string) => void` | | Обработчик выбора строки |
| `onSelectAll` | `() => void` | | Обработчик выбора всех |
| `isAllSelected` | `boolean` | | Все выбраны |
| `isIndeterminate` | `boolean` | | Частичный выбор |
| `sortState` | `SortState` | | Состояние сортировки |
| `onSort` | `(field: string) => void` | | Обработчик сортировки |
| `pageSize` | `number` | | Размер страницы |
| `onPageSizeChange` | `(size: number) => void` | | Обработчик изменения размера |
| `columnSettings` | `object` | | Настройки колонок |
| `isLoading` | `boolean` | | Состояние загрузки |
| `emptyMessage` | `string` | | Сообщение при пустых данных |
| `className` | `string` | | Дополнительный CSS класс |

### ColumnDef

```typescript
interface ColumnDef<T = unknown> {
  key: string;                    // Уникальный ключ
  label: string;                  // Отображаемое название
  width: string;                  // CSS ширина (например, '100px', '1fr', 'minmax(100px, 2fr)')
  sortable: boolean;              // Возможность сортировки
  visible: boolean;               // Видимость по умолчанию
  order: number;                  // Порядок отображения
  align?: 'left' | 'center' | 'right'; // Выравнивание
  render?: (item: T, column: ColumnDef<T>) => React.ReactNode; // Кастомный рендерер
}
```

### Хуки

#### useTableSettings

```typescript
const {
  columns,              // Текущие колонки
  visibleColumns,       // Видимые колонки
  pageSize,             // Размер страницы
  setPageSize,          // Установить размер страницы
  isLoaded,             // Загружены ли настройки
  toggleColumnVisibility, // Переключить видимость колонки
  moveColumn,           // Переместить колонку
  resetSettings,        // Сбросить настройки
  gridTemplateColumns,  // CSS grid-template-columns
} = useTableSettings<T>(tableId, defaultColumns, defaultPageSize);
```

#### useTableSelection

```typescript
const {
  selectedIds,          // Set<string> выбранных ID
  isAllSelected,        // Все выбраны
  isIndeterminate,      // Частичный выбор
  selectAll,            // Выбрать все/снять выбор
  selectRow,            // Выбрать строку
  clearSelection,       // Очистить выбор
} = useTableSelection(itemIds);
```

## Стилизация

Все стили находятся в `styles/Table.module.css` и используют CSS переменные из темы:

- `--background` - фон
- `--foreground` - текст
- `--border` - границы
- `--primary` - основной цвет
- `--accent` - акцентный цвет
- `--muted-foreground` - приглушенный текст
- `--card` - фон карточки
- `--radius` - скругление углов

Для кастомизации можно переопределить эти переменные или создать собственные стили.

## Примеры использования в проекте

### Таблица тест-кейсов

См. `features/testcases/components/TestCasesTable/TestCasesTableNew.tsx`

### Создание новой таблицы

1. Определите интерфейс данных
2. Создайте конфигурацию колонок
3. Используйте хуки для управления состоянием
4. Добавьте кастомные рендереры для ячеек
5. Интегрируйте с вашим store/API