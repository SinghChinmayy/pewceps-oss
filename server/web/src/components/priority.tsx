import { closestCenter, DndContext, KeyboardSensor, PointerSensor, useSensor, useSensors, type DragEndEvent } from "@dnd-kit/core"
import { arrayMove, SortableContext, sortableKeyboardCoordinates, useSortable, verticalListSortingStrategy } from "@dnd-kit/sortable"
import { CSS } from "@dnd-kit/utilities"
import { ListOrderedIcon, MenuIcon } from "lucide-react"
import { useState } from "react"
import { Dot, ErrorAlert } from "@/components/common"
import { Button } from "@/components/ui/button"
import { Popover, PopoverContent, PopoverDescription, PopoverHeader, PopoverTitle, PopoverTrigger } from "@/components/ui/popover"
import { Switch } from "@/components/ui/switch"
import { api, type DataType, type RankedSource } from "@/lib/api"
import { TITLES } from "@/lib/format"
import { cn } from "@/lib/utils"

function PriorityRow({ source, type, disabled, onToggle }: { source: RankedSource; type: DataType; disabled: boolean; onToggle: (value: boolean) => void }) {
  const { attributes, listeners, setNodeRef, setActivatorNodeRef, transform, transition, isDragging } = useSortable({ id: source.id, disabled })
  return (
    <li
      ref={setNodeRef}
      // Rows only move up and down.
      style={{ transform: CSS.Translate.toString(transform && { ...transform, x: 0 }), transition }}
      className={cn("flex items-center gap-2 py-2", isDragging && "relative z-10 rounded-md bg-muted shadow-md")}
    >
      <Button
        ref={setActivatorNodeRef}
        variant="ghost"
        size="icon"
        className="cursor-grab touch-none text-muted-foreground active:cursor-grabbing"
        aria-label={`Reorder ${source.name}`}
        disabled={disabled}
        {...attributes}
        {...listeners}
      >
        <MenuIcon />
      </Button>
      <Dot index={source.color} />
      <span className="min-w-0 flex-1 truncate">
        {source.name}
        {!source.globalEnabled && <span className="text-muted-foreground"> (off everywhere)</span>}
      </span>
      <Switch aria-label={`Use ${source.name} for ${TITLES[type]}`} checked={source.enabled} disabled={disabled} onCheckedChange={onToggle} />
    </li>
  )
}

/** One data type's sources, highest priority first: drag to reorder, switch to leave out. */
export function PriorityList({ type, sources, onChange }: { type: DataType; sources: RankedSource[]; onChange: () => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState("")
  // The dropped order, shown until the server's list has caught up with it.
  const [dropped, setDropped] = useState<number[] | null>(null)
  const sensors = useSensors(useSensor(PointerSensor), useSensor(KeyboardSensor, { coordinateGetter: sortableKeyboardCoordinates }))
  const saved = sources.map((s) => s.id)
  // Also forgotten if a sync added a source in the meantime.
  if (dropped && (saved.join() === dropped.join() || saved.length !== dropped.length)) setDropped(null)
  const list = dropped ? [...sources].sort((a, b) => dropped.indexOf(a.id) - dropped.indexOf(b.id)) : sources

  async function save(body: unknown) {
    setBusy(true)
    setError("")
    try {
      await api(`/preferences/${type}`, "PUT", body)
    } catch (e) {
      setDropped(null)
      setError((e as Error).message)
    } finally {
      setBusy(false)
      onChange()
    }
  }
  const onDragEnd = ({ active, over }: DragEndEvent) => {
    if (!over || active.id === over.id) return
    const ids = list.map((s) => s.id)
    const order = arrayMove(ids, ids.indexOf(Number(active.id)), ids.indexOf(Number(over.id)))
    setDropped(order)
    void save({ order })
  }

  if (!sources.length) return <p className="text-sm text-muted-foreground">No source has this data yet.</p>
  return (
    <>
      {error && <ErrorAlert message={error} />}
      <DndContext sensors={sensors} collisionDetection={closestCenter} onDragEnd={onDragEnd}>
        <SortableContext items={list.map((s) => s.id)} strategy={verticalListSortingStrategy}>
          <ol className="flex flex-col divide-y">
            {list.map((s) => (
              <PriorityRow key={s.id} source={s} type={type} disabled={busy} onToggle={(value) => save({ enabled: { id: s.id, value } })} />
            ))}
          </ol>
        </SortableContext>
      </DndContext>
    </>
  )
}

/** The same list, tucked behind a small button on a type's page. */
export function PriorityButton(props: { type: DataType; sources: RankedSource[]; onChange: () => void }) {
  return (
    <Popover>
      <PopoverTrigger asChild>
        <Button variant="ghost" size="icon" className="text-muted-foreground" aria-label="Source priority" title="Source priority">
          <ListOrderedIcon />
        </Button>
      </PopoverTrigger>
      <PopoverContent align="end" className="max-h-(--radix-popover-content-available-height) w-80 overflow-y-auto">
        <PopoverHeader>
          <PopoverTitle>Source priority</PopoverTitle>
          <PopoverDescription>Drag to reorder. The highest source with data wins each day.</PopoverDescription>
        </PopoverHeader>
        <PriorityList {...props} />
      </PopoverContent>
    </Popover>
  )
}
