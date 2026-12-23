import { AlertCircleIcon } from "lucide-react"
import type { ReactNode } from "react"
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Empty, EmptyContent, EmptyDescription, EmptyHeader, EmptyTitle } from "@/components/ui/empty"
import { color } from "@/lib/format"

export function Dot({ index }: { index: number }) {
  return <span aria-hidden className="size-2 shrink-0 rounded-full" style={{ background: color(index) }} />
}

export function SourceBadge({ source }: { source: { name: string; color: number } }) {
  return (
    <Badge variant="outline">
      <Dot index={source.color} />
      <span className="truncate">{source.name}</span>
    </Badge>
  )
}

export function ErrorAlert({ message, retry }: { message: string; retry?: () => void }) {
  return (
    <Alert variant="destructive">
      <AlertCircleIcon />
      <AlertTitle>Something went wrong</AlertTitle>
      <AlertDescription>
        {message}
        {retry && (
          <Button variant="outline" size="sm" onClick={retry}>
            Try again
          </Button>
        )}
      </AlertDescription>
    </Alert>
  )
}

export function Nothing({ title, text, children }: { title: string; text: string; children?: ReactNode }) {
  return (
    <Empty className="border">
      <EmptyHeader>
        <EmptyTitle>{title}</EmptyTitle>
        <EmptyDescription>{text}</EmptyDescription>
      </EmptyHeader>
      {children && <EmptyContent>{children}</EmptyContent>}
    </Empty>
  )
}
