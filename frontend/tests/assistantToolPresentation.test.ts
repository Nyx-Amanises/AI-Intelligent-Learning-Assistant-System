import { describe, expect, it } from 'vitest'
import { readableToolName, toolEntityLinks, toolQueryObject } from '@/utils/assistantToolPresentation'

describe('assistantToolPresentation ecosystem tools', () => {
  it('renders readable names, query summaries, and navigation links for note, wrong question, and resource tools', () => {
    expect(readableToolName('note.personal')).toBe('个人笔记联动')
    expect(readableToolName('wrong_question.analyze')).toBe('错题本错因分析')
    expect(readableToolName('study_resource.recommend')).toBe('学习资源库推荐')

    const noteLinks = toolEntityLinks({
      id: 1,
      toolName: 'note.personal',
      status: 'SUCCESS',
      toolArgsJson: JSON.stringify({ action: 'SAVE', title: '事务隔离级别' }),
      toolResultJson: JSON.stringify({
        action: 'SAVE',
        notes: [{ id: 42, title: '事务隔离级别' }]
      })
    })
    expect(noteLinks).toHaveLength(1)
    expect(noteLinks[0]?.to).toEqual({ path: '/notes', query: { noteId: 42 } })

    const wrongLinks = toolEntityLinks({
      id: 2,
      toolName: 'wrong_question.analyze',
      status: 'SUCCESS',
      toolResultJson: JSON.stringify({
        focusKnowledgePoint: 'B+树索引',
        recommendedResources: [{ id: 66, title: '数据库系统概论' }]
      })
    })
    expect(wrongLinks).toHaveLength(2)
    expect(wrongLinks[0]?.to).toEqual({ path: '/wrong-questions', query: { knowledgePoint: 'B+树索引' } })
    expect(wrongLinks[1]?.to).toEqual({ path: '/resources', query: { resourceId: 66 } })

    const resourceCall = {
      id: 3,
      toolName: 'study_resource.recommend',
      status: 'SUCCESS',
      toolArgsJson: JSON.stringify({ knowledgePoint: '虚拟内存' }),
      toolResultJson: JSON.stringify({
        resources: [{ id: 91, title: '操作系统原理精讲' }]
      })
    }
    expect(toolQueryObject(resourceCall)).toContain('虚拟内存')
    expect(toolEntityLinks(resourceCall)[0]?.to).toEqual({ path: '/resources', query: { resourceId: 91 } })
  })
})
