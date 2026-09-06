export type Role = 'RESIDENT' | 'STAFF' | 'ADMIN'
export type Category = 'PLUMBING' | 'FACILITY' | 'ENVIRONMENT' | 'OTHER'
export type RepairStatus = 'PENDING' | 'ASSIGNED' | 'PROCESSING' | 'CONFIRMING' | 'COMPLETED' | 'CANCELLED'
export interface User { id:number; username:string; displayName:string; phone:string; role:Role; enabled:boolean; houseId:number|null; houseLabel:string|null }
export interface Staff extends User { skills:Category[] }
export interface House { id:number; building:string; unit:string; room:string; label:string }
export interface Binding { id:number; userId:number; displayName:string; houseId:number; houseLabel:string; status:'PENDING'|'APPROVED'|'REJECTED'; reason:string; createdAt:string }
export interface Attachment { id:number; name:string; url:string }
export interface History { id:number; actorName:string; fromStatus:string|null; toStatus:string; note:string; createdAt:string }
export interface Rating { score:number; comment:string; createdAt:string }
export interface Repair { id:number; title:string; description:string; location:string; category:Category; status:RepairStatus; residentId:number; residentName:string; assigneeId:number|null; assigneeName:string|null; assignmentReason:string; createdAt:string; completedAt:string|null }
export interface RepairDetail extends Repair { history:History[]; attachments:Attachment[]; rating:Rating|null }
export interface Complaint { id:number; title:string; content:string; residentId:number; residentName:string; status:'PENDING'|'PROCESSING'|'CLOSED'; reply:string; createdAt:string; closedAt:string|null }
export interface Announcement { id:number; title:string; content:string; pinned:boolean; status:'DRAFT'|'PUBLISHED'|'WITHDRAWN'; createdAt:string }
export interface Activity { id:number; title:string; content:string; location:string; startsAt:string; endsAt:string; registrationDeadline:string; capacity:number; registeredCount:number; status:'DRAFT'|'PUBLISHED'|'CANCELLED'; registered:boolean; createdAt:string }
export interface Knowledge { id:number; title:string; keywords:string; content:string; status:'DRAFT'|'PUBLISHED'; createdAt:string }
export interface Answer { answer:string; mode:'MODEL'|'RETRIEVAL'|'NO_RESULT'; sources:Knowledge[] }
export interface Notice { id:number; title:string; content:string; read:boolean; createdAt:string }
export interface Statistics { totalRepairs:number; unfinishedRepairs:number; averageHours:number; averageRating:number; totalRegistrations:number; categories:{category:Category;count:number}[]; statuses:{status:RepairStatus;count:number}[] }
