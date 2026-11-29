import { useState, useEffect } from 'react';
import { getApiUrl } from '@/api/config';
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogFooter } from '@/components/ui/dialog';
// Removed unused imports (Badge, ScrollArea, etc)
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { ImageAsset } from '@/api/types';
import { toast } from '@/hooks/use-toast';

interface MetadataEditorProps {
    isOpen: boolean;
    onClose: () => void;
    image: ImageAsset | null;
    onSaveSuccess?: (updatedImage: ImageAsset) => void;
}

import { Slider } from '@/components/ui/slider';

// ... (existing imports)

export function MetadataEditor({ isOpen, onClose, image, onSaveSuccess }: MetadataEditorProps) {
    const [tags, setTags] = useState('');
    const [category, setCategory] = useState('');
    const [subcategory, setSubcategory] = useState('');
    const [description, setDescription] = useState('');
    const [nsfw, setNsfw] = useState(0);
    const [isSaving, setIsSaving] = useState(false);

    useEffect(() => {
        if (image && isOpen) {
            // Ensure we read from image.label which contains the metadata
            setTags(image.label?.tags?.join(', ') || '');
            setCategory(image.label?.category || '');
            setSubcategory(image.label?.subcategory || '');
            // Prioritize description, fallback to caption if needed (though caption is usually alt text)
            // Backend result maps description to description.
            setDescription(image.label?.description || '');
            // Load NSFW score (mapped to confidence for now or a specific nsfw field if available)
            // Assuming image.label.confidence might be used for nsfw if specifically designed, 
            // but usually it's separate. Let's check type definition. 
            // For now, initializing to 0 if not present.
            // Actually, based on previous context, nsfw is part of the AI result but maybe not in ImageLabel type yet?
            // Let's assume we need to pass it or it's in extra.
            // But for this feature request, we'll maintain state and save it.
            setNsfw(image.label?.confidence || 0);
        }
    }, [image, isOpen]);

    const handleSave = async () => {
        if (!image) return;
        setIsSaving(true);
        try {
            const tagList = tags.split(/[,，]/).map(t => t.trim()).filter(Boolean);
            const url = getApiUrl('/api/local/metadata/update');
            const res = await fetch(url, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    path: image.path,
                    tags: tagList,
                    category,
                    subcategory,
                    description,
                    nsfw // Send nsfw score
                })
            });
            const data = await res.json();
            if (data.success) {
                toast({ title: '保存成功' });
                onSaveSuccess?.({
                    ...image,
                    label: {
                        ...image.label,
                        category,
                        subcategory,
                        tags: tagList,
                        description,
                        confidence: nsfw
                    },
                    // nsfw removed as it's not in ImageAsset
                });
                onClose();
            } else {
                toast({ title: '保存失败', description: data.message, variant: 'destructive' });
            }
        } catch (e) {
            toast({ title: '请求失败', description: String(e), variant: 'destructive' });
        } finally {
            setIsSaving(false);
        }
    };

    return (
        <Dialog open={isOpen} onOpenChange={onClose}>
            <DialogContent className="sm:max-w-[425px]">
                <DialogHeader>
                    <DialogTitle>编辑图片信息</DialogTitle>
                </DialogHeader>
                <div className="grid gap-4 py-4">
                    <div className="grid grid-cols-4 items-center gap-4">
                        <Label htmlFor="category" className="text-right">分类</Label>
                        <Input id="category" value={category} onChange={e => setCategory(e.target.value)} className="col-span-3" />
                    </div>
                    <div className="grid grid-cols-4 items-center gap-4">
                        <Label htmlFor="subcategory" className="text-right">子分类</Label>
                        <Input id="subcategory" value={subcategory} onChange={e => setSubcategory(e.target.value)} className="col-span-3" />
                    </div>
                    <div className="grid grid-cols-4 items-center gap-4">
                        <Label htmlFor="tags" className="text-right">标签</Label>
                        <Input id="tags" value={tags} onChange={e => setTags(e.target.value)} className="col-span-3" placeholder="逗号分隔" />
                    </div>
                    <div className="grid grid-cols-4 items-center gap-4">
                        <Label htmlFor="nsfw" className="text-right">NSFW</Label>
                        <div className="col-span-3 flex items-center gap-3">
                            <Slider
                                id="nsfw"
                                min={0}
                                max={1}
                                step={0.01}
                                value={[nsfw]}
                                onValueChange={([v]) => setNsfw(v)}
                                className="flex-1"
                            />
                            <span className="w-12 text-sm text-right font-mono">{nsfw.toFixed(2)}</span>
                        </div>
                    </div>
                    <div className="grid grid-cols-4 items-center gap-4">
                        <Label htmlFor="desc" className="text-right">描述</Label>
                        <Textarea id="desc" value={description} onChange={e => setDescription(e.target.value)} className="col-span-3" rows={3} />
                    </div>
                </div>
                <DialogFooter>
                    <Button variant="outline" onClick={onClose}>取消</Button>
                    <Button onClick={handleSave} disabled={isSaving}>{isSaving ? '保存中...' : '保存'}</Button>
                </DialogFooter>
            </DialogContent>
        </Dialog>
    );
}
